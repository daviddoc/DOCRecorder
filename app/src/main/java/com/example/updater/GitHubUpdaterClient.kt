package com.example.updater

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.example.BuildConfig
import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.TimeUnit

@JsonClass(generateAdapter = true)
data class RemoteVersionInfo(
    val versionCode: Int,
    val versionName: String,
    val publishedAt: String = "",
    val apkUrl: String,
    val changelog: String = ""
)

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    data class UpToDate(val checkedAtMs: Long) : UpdateStatus
    data class UpdateAvailable(val remote: RemoteVersionInfo) : UpdateStatus
    data class Downloading(val percent: Int, val remote: RemoteVersionInfo) : UpdateStatus
    data class ReadyToInstall(val apkFile: File, val remote: RemoteVersionInfo) : UpdateStatus
    data class Error(val message: String) : UpdateStatus
}

/**
 * Checks single rolling release tag (`latest`) via `version.json`, compares strictly increasing
 * `versionCode`, downloads the signed APK with progress, and launches system installation via FileProvider.
 */
class GitHubUpdaterClient(private val context: Context) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val moshi = Moshi.Builder()
        .addLast(KotlinJsonAdapterFactory())
        .build()
    private val adapter = moshi.adapter(RemoteVersionInfo::class.java)

    private val _status = MutableStateFlow<UpdateStatus>(UpdateStatus.Idle)
    val status: StateFlow<UpdateStatus> = _status.asStateFlow()

    fun dismissPrompt() {
        _status.value = UpdateStatus.Idle
    }

    suspend fun checkForUpdates(
        repoOwner: String,
        repoName: String,
        strictOfflineMode: Boolean,
        silent: Boolean = false
    ) = withContext(Dispatchers.IO) {
        if (strictOfflineMode) {
            if (!silent) {
                _status.value = UpdateStatus.Error("Modo estrictamente offline activo.")
            }
            return@withContext
        }
        if (repoOwner.isBlank() || repoName.isBlank()) {
            if (!silent) {
                _status.value = UpdateStatus.Error(
                    "Instala el APK de GitHub Releases (latest) para comprobar actualizaciones sin configurar usuario, o indícalo en Modo experto."
                )
            }
            return@withContext
        }

        _status.value = UpdateStatus.Checking
        val url = "https://github.com/$repoOwner/$repoName/releases/download/latest/version.json"

        runCatching {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/json")
                .header("Cache-Control", "no-cache")
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("HTTP ${response.code} al consultar version.json en latest")
                }
                val json = response.body?.string().orEmpty()
                val remote = adapter.fromJson(json) ?: error("Formato inválido de version.json")

                if (remote.versionCode > BuildConfig.VERSION_CODE) {
                    _status.value = UpdateStatus.UpdateAvailable(remote)
                } else {
                    _status.value = UpdateStatus.UpToDate(System.currentTimeMillis())
                }
            }
        }.onFailure { err ->
            if (silent) {
                _status.value = UpdateStatus.Idle
            } else {
                _status.value = UpdateStatus.Error("No se pudo comprobar: ${err.message}")
            }
        }
    }

    suspend fun downloadAndPrepareApk(remote: RemoteVersionInfo) = withContext(Dispatchers.IO) {
        _status.value = UpdateStatus.Downloading(0, remote)
        runCatching {
            val dir = File(context.cacheDir, "updates").apply { mkdirs() }
            val apkFile = File(dir, "DOCRecorder-${remote.versionName}.apk")
            val request = Request.Builder().url(remote.apkUrl).build()

            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) error("Error HTTP ${response.code} al descargar APK")
                val body = response.body ?: error("APK vacío")
                val total = body.contentLength()
                body.byteStream().use { input ->
                    FileOutputStream(apkFile).use { output ->
                        val buf = ByteArray(64 * 1024)
                        var copied = 0L
                        var read = input.read(buf)
                        while (read != -1) {
                            output.write(buf, 0, read)
                            copied += read
                            if (total > 0L) {
                                val pct = ((copied * 100L) / total).toInt().coerceIn(0, 100)
                                _status.value = UpdateStatus.Downloading(pct, remote)
                            }
                            read = input.read(buf)
                        }
                    }
                }
            }
            _status.value = UpdateStatus.ReadyToInstall(apkFile, remote)
            launchApkInstaller(apkFile)
        }.onFailure { err ->
            _status.value = UpdateStatus.Error("Error descargando actualización: ${err.message}")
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
}
