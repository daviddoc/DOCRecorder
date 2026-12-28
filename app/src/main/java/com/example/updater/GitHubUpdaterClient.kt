package com.example.updater

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.util.concurrent.TimeUnit
import kotlin.coroutines.coroutineContext

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class UpToDate(val checkedAtMs: Long) : UpdateStatus
    data class UpdateAvailable(val update: ValidatedUpdate, val bannerDismissed: Boolean = false) : UpdateStatus
    data class Downloading(val percent: Int, val update: ValidatedUpdate) : UpdateStatus
    data class Verifying(val update: ValidatedUpdate) : UpdateStatus
    data class ReadyToInstall(
        val apkFile: File,
        val update: ValidatedUpdate,
        val needsInstallPermission: Boolean = false
    ) : UpdateStatus
    data class Error(val message: String, val lastAvailable: ValidatedUpdate? = null) : UpdateStatus
}

/**
 * DOC numbered-release updater client for Android:
 * - Queries https://api.github.com/repos/daviddoc/DOCRecorder/releases/latest with bounded reads and User-Agent.
 * - Validates SemVer, platform/arch manifest, URL origin, asset size, version_code, and SHA-256.
 * - Downloads via DownloadManager into getExternalFilesDir("updates"), verifies size + SHA-256,
 *   and opens the system installer via FileProvider (REQUEST_INSTALL_PACKAGES).
 * - Never checks automatically on local builds (BuildConfig.BUILD_NUMBER <= 0) or within 5 min.
 */
class GitHubUpdaterClient(private val context: Context) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val releaseAdapter = moshi.adapter(GitHubReleaseDto::class.java)
    private val manifestAdapter = moshi.adapter(UpdateManifestDto::class.java)

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    val isLocalBuild: Boolean
        get() = BuildConfig.BUILD_NUMBER <= 0

    val installedVersionDisplay: String
        get() = if (BuildConfig.BUILD_NUMBER > 0 && BuildConfig.COMMIT_SHA.isNotBlank()) {
            "${BuildConfig.VERSION_NAME} · compilación ${BuildConfig.BUILD_NUMBER} · ${BuildConfig.COMMIT_SHA}"
        } else {
            "${BuildConfig.VERSION_NAME} · compilación local"
        }

    private val userAgent: String
        get() = "DOCRecorder/${BuildConfig.VERSION_NAME} (Android; build=${BuildConfig.BUILD_NUMBER})"

    fun dismissBanner() {
        val cur = _status.value
        if (cur is UpdateStatus.UpdateAvailable) {
            _status.value = cur.copy(bannerDismissed = true)
        } else if (cur is UpdateStatus.Error && cur.lastAvailable != null) {
            _status.value = UpdateStatus.UpdateAvailable(cur.lastAvailable, bannerDismissed = true)
        }
    }

    suspend fun checkForUpdates(
        strictOfflineMode: Boolean,
        silent: Boolean,
        lastCheckedMs: Long = 0L,
        onCheckedTimestamp: suspend (Long) -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        // Las compilaciones locales nunca buscan actualizaciones
        if (isLocalBuild) {
            if (!silent) {
                _status.value = UpdateStatus.Error(
                    "Compilación local: las actualizaciones solo están activas en versiones compiladas desde GitHub Actions."
                )
            }
            return@withContext
        }

        if (strictOfflineMode) {
            if (!silent) {
                _status.value = UpdateStatus.Error("Modo estrictamente offline activo.")
            }
            return@withContext
        }

        val now = System.currentTimeMillis()
        if (silent && lastCheckedMs > 0L && (now - lastCheckedMs) < MIN_AUTO_CHECK_INTERVAL_MS) {
            return@withContext
        }

        val previousAvailable = when (val s = _status.value) {
            is UpdateStatus.UpdateAvailable -> s.update
            is UpdateStatus.Error -> s.lastAvailable
            else -> null
        }

        if (!silent) {
            _status.value = UpdateStatus.Checking
        }

        runCatching {
            val releaseJson = fetchBoundedString(
                url = UpdateValidator.LATEST_RELEASE_API_URL,
                accept = "application/vnd.github+json",
                maxBytes = UpdateValidator.MAX_API_BYTES
            )
            val release = releaseAdapter.fromJson(releaseJson)
                ?: error("Respuesta de GitHub Releases no válida.")

            onCheckedTimestamp(System.currentTimeMillis())

            val manifestAsset = UpdateValidator.validateReleaseForManifest(
                release = release,
                installedVersion = BuildConfig.VERSION_NAME
            ).getOrElse { err ->
                if (err is NoUpdateAvailableException) {
                    _status.value = if (silent) UpdateStatus.Idle else UpdateStatus.UpToDate(System.currentTimeMillis())
                    return@withContext
                }
                throw err
            }

            val manifestJson = fetchBoundedString(
                url = manifestAsset.browserDownloadUrl,
                accept = "application/json",
                maxBytes = UpdateValidator.MAX_MANIFEST_BYTES
            )
            val manifest = manifestAdapter.fromJson(manifestJson)
                ?: error("Formato de manifiesto JSON no válido.")

            val validated = UpdateValidator.validateManifest(
                release = release,
                manifest = manifest,
                installedVersion = BuildConfig.VERSION_NAME,
                installedVersionCode = BuildConfig.VERSION_CODE
            ).getOrElse { err ->
                if (err is NoUpdateAvailableException) {
                    _status.value = if (silent) UpdateStatus.Idle else UpdateStatus.UpToDate(System.currentTimeMillis())
                    return@withContext
                }
                throw err
            }

            _status.value = UpdateStatus.UpdateAvailable(validated, bannerDismissed = false)
        }.onFailure { err ->
            if (silent) {
                if (previousAvailable != null) {
                    _status.value = UpdateStatus.UpdateAvailable(previousAvailable, bannerDismissed = true)
                } else {
                    _status.value = UpdateStatus.Idle
                }
            } else {
                _status.value = UpdateStatus.Error(
                    message = "No se pudo comprobar: ${err.message ?: "error de red"}",
                    lastAvailable = previousAvailable
                )
            }
        }
    }

    suspend fun downloadAndInstall(update: ValidatedUpdate) = withContext(Dispatchers.IO) {
        _status.value = UpdateStatus.Downloading(0, update)
        val updatesDir = context.getExternalFilesDir(UPDATES_SUBDIR)
            ?: File(context.cacheDir, UPDATES_SUBDIR).apply { mkdirs() }
        if (!updatesDir.exists()) updatesDir.mkdirs()

        // Limpiar descargas previas en la carpeta privada
        updatesDir.listFiles()?.forEach { old ->
            if (old.isFile && old.name.endsWith(".apk", ignoreCase = true)) {
                runCatching { old.delete() }
            }
        }

        val targetFile = File(updatesDir, update.fileName)
        runCatching {
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(Uri.parse(update.downloadUrl))
                .setTitle("DOCRecorder ${update.version}")
                .setDescription("Descargando actualización de DOCRecorder")
                .addRequestHeader("User-Agent", userAgent)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
                .setDestinationInExternalFilesDir(context, UPDATES_SUBDIR, update.fileName)

            val downloadId = dm.enqueue(request)
            var finished = false
            while (!finished) {
                coroutineContext.ensureActive()
                val query = DownloadManager.Query().setFilterById(downloadId)
                dm.query(query)?.use { cursor ->
                    if (!cursor.moveToFirst()) {
                        error("La descarga fue cancelada por el sistema.")
                    }
                    val statusIdx = cursor.getColumnIndex(DownloadManager.COLUMN_STATUS)
                    val soFarIdx = cursor.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    val totalIdx = cursor.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val reasonIdx = cursor.getColumnIndex(DownloadManager.COLUMN_REASON)

                    val dmStatus = if (statusIdx >= 0) cursor.getInt(statusIdx) else DownloadManager.STATUS_FAILED
                    val downloaded = if (soFarIdx >= 0) cursor.getLong(soFarIdx) else 0L
                    val total = if (totalIdx >= 0) cursor.getLong(totalIdx) else update.sizeBytes
                    val denom = if (total > 0L) total else update.sizeBytes

                    when (dmStatus) {
                        DownloadManager.STATUS_PENDING,
                        DownloadManager.STATUS_RUNNING,
                        DownloadManager.STATUS_PAUSED -> {
                            val pct = if (denom > 0L) {
                                ((downloaded * 100L) / denom).toInt().coerceIn(0, 99)
                            } else 0
                            _status.value = UpdateStatus.Downloading(pct, update)
                        }
                        DownloadManager.STATUS_SUCCESSFUL -> {
                            _status.value = UpdateStatus.Downloading(100, update)
                            finished = true
                        }
                        DownloadManager.STATUS_FAILED -> {
                            val reason = if (reasonIdx >= 0) cursor.getInt(reasonIdx) else -1
                            error("Descarga fallida (código DownloadManager $reason).")
                        }
                    }
                } ?: error("No se pudo consultar el estado de DownloadManager.")
                if (!finished) {
                    delay(300L)
                }
            }

            _status.value = UpdateStatus.Verifying(update)
            UpdateValidator.verifyDownloadedFile(
                file = targetFile,
                expectedSize = update.sizeBytes,
                expectedSha256 = update.sha256
            ).getOrThrow()

            val needsPerm = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            _status.value = UpdateStatus.ReadyToInstall(targetFile, update, needsInstallPermission = needsPerm)

            if (needsPerm) {
                openUnknownSourcesSettings()
            } else {
                launchApkInstaller(targetFile)
            }
        }.onFailure { err ->
            runCatching { targetFile.delete() }
            _status.value = UpdateStatus.Error(
                message = "Error al descargar o comprobar: ${err.message ?: "error desconocido"}",
                lastAvailable = update
            )
        }
    }

    fun openUnknownSourcesSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        }
    }

    fun launchApkInstaller(apkFile: File) {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    fun openReleasesInBrowser(url: String = UpdateValidator.RELEASES_PAGE_URL) {
        val safeUrl = if (UpdateValidator.isAllowedReleasePageUrl(url)) {
            url
        } else {
            UpdateValidator.RELEASES_PAGE_URL
        }
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(safeUrl))
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }

    private fun fetchBoundedString(url: String, accept: String, maxBytes: Long): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", accept)
            .header("User-Agent", userAgent)
            .header("Cache-Control", "no-cache")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("HTTP ${response.code} al consultar GitHub")
            }
            val body = response.body ?: error("Respuesta vacía de GitHub")
            val contentLength = body.contentLength()
            if (contentLength > maxBytes) {
                error("La respuesta supera el tamaño máximo permitido.")
            }
            return readStreamWithLimit(body.byteStream(), maxBytes)
        }
    }

    private fun readStreamWithLimit(input: InputStream, maxBytes: Long): String {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(8 * 1024)
        var total = 0L
        var read = input.read(buf)
        while (read != -1) {
            total += read
            if (total > maxBytes) {
                error("La respuesta supera el límite de $maxBytes bytes.")
            }
            out.write(buf, 0, read)
            read = input.read(buf)
        }
        return out.toString(Charsets.UTF_8.name())
    }

    companion object {
        private const val UPDATES_SUBDIR = "updates"
        const val MIN_AUTO_CHECK_INTERVAL_MS = 5L * 60L * 1000L
    }
}
