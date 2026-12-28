package com.example.updater

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

@JsonClass(generateAdapter = true)
data class GitHubReleaseDto(
    @Json(name = "tag_name") val tagName: String = "",
    val name: String = "",
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @Json(name = "published_at") val publishedAt: String? = null,
    @Json(name = "html_url") val htmlUrl: String? = null,
    val assets: List<GitHubAssetDto> = emptyList()
)

@JsonClass(generateAdapter = true)
data class GitHubAssetDto(
    val name: String = "",
    val size: Long = 0L,
    @Json(name = "browser_download_url") val browserDownloadUrl: String = ""
)

@JsonClass(generateAdapter = true)
data class UpdateManifestDto(
    val version: String = "",
    val compilacion: Int = 0,
    val commit: String = "",
    val fecha: String = "",
    val plataforma: String = "",
    val arquitectura: String = "",
    val canal: String = "",
    val archivo: String = "",
    val tamano: Long = 0L,
    val sha256: String = "",
    val tag: String = "",
    @Json(name = "version_code") val versionCode: Int? = null
)

data class ValidatedUpdate(
    val version: String,
    val versionCode: Int,
    val tag: String,
    val buildNumber: Int,
    val commit: String,
    val publishedAtIso: String,
    val fileName: String,
    val sizeBytes: Long,
    val sha256: String,
    val downloadUrl: String,
    val releaseUrl: String,
    val changelogMarkdown: String
)

/**
 * Pure JVM validator for DOC GitHub Releases, platform manifests, and SHA-256 download integrity.
 */
object UpdateValidator {
    const val REPO_OWNER = "daviddoc"
    const val REPO_NAME = "DOCRecorder"
    const val EXPECTED_PLATFORM = "android"
    const val EXPECTED_ARCH = "arm64"
    const val EXPECTED_CHANNEL = "estable"
    const val MANIFEST_ASSET_NAME = "DOCRecorder-android-arm64.json"
    const val RELEASES_PAGE_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases"
    const val LATEST_RELEASE_API_URL = "https://api.github.com/repos/$REPO_OWNER/$REPO_NAME/releases/latest"
    const val MAX_API_BYTES = 512 * 1024L
    const val MAX_MANIFEST_BYTES = 64 * 1024L
    const val MAX_NOTES_CHARS = 8_000

    private val SHA256_REGEX = Regex("^[0-9a-fA-F]{64}$")

    fun allowedDownloadPrefix(tag: String): String =
        "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/$tag/"

    fun isAllowedReleasePageUrl(url: String): Boolean =
        url.startsWith(RELEASES_PAGE_URL)

    fun validateReleaseForManifest(
        release: GitHubReleaseDto,
        installedVersion: String
    ): Result<GitHubAssetDto> {
        if (release.draft || release.prerelease) {
            return Result.failure(IllegalArgumentException("La release es borrador o prerelease."))
        }
        val installedSemVer = SemVer.parse(installedVersion)
            ?: return Result.failure(IllegalArgumentException("Versión instalada inválida: $installedVersion"))
        val remoteSemVer = SemVer.parse(release.tagName)
            ?: return Result.failure(IllegalArgumentException("Etiqueta SemVer inválida: ${release.tagName}"))

        if (remoteSemVer <= installedSemVer) {
            return Result.failure(NoUpdateAvailableException("No hay una versión más reciente."))
        }

        val manifestAsset = release.assets.firstOrNull { it.name == MANIFEST_ASSET_NAME }
            ?: return Result.failure(IllegalArgumentException("Falta el manifiesto $MANIFEST_ASSET_NAME en la release."))

        val prefix = allowedDownloadPrefix(release.tagName)
        if (!manifestAsset.browserDownloadUrl.startsWith(prefix)) {
            return Result.failure(IllegalArgumentException("URL de manifiesto fuera del repositorio oficial."))
        }
        if (manifestAsset.size <= 0L || manifestAsset.size > MAX_MANIFEST_BYTES) {
            return Result.failure(IllegalArgumentException("Tamaño del manifiesto fuera de límites."))
        }
        return Result.success(manifestAsset)
    }

    fun validateManifest(
        release: GitHubReleaseDto,
        manifest: UpdateManifestDto,
        installedVersion: String,
        installedVersionCode: Int
    ): Result<ValidatedUpdate> {
        if (release.draft || release.prerelease) {
            return Result.failure(IllegalArgumentException("La release es borrador o prerelease."))
        }
        val installedSemVer = SemVer.parse(installedVersion)
            ?: return Result.failure(IllegalArgumentException("Versión instalada inválida."))
        val tagSemVer = SemVer.parse(release.tagName)
            ?: return Result.failure(IllegalArgumentException("Etiqueta SemVer inválida."))
        val manifestSemVer = SemVer.parse(manifest.version)
            ?: return Result.failure(IllegalArgumentException("Versión del manifiesto inválida."))

        if (manifestSemVer != tagSemVer) {
            return Result.failure(IllegalArgumentException("La versión del manifiesto no coincide con la etiqueta."))
        }
        if (manifest.tag.isNotBlank() && manifest.tag != release.tagName) {
            return Result.failure(IllegalArgumentException("La etiqueta del manifiesto no coincide con la release."))
        }
        if (tagSemVer <= installedSemVer) {
            return Result.failure(NoUpdateAvailableException("Ya tienes la última versión."))
        }
        if (manifest.plataforma != EXPECTED_PLATFORM || manifest.arquitectura != EXPECTED_ARCH) {
            return Result.failure(IllegalArgumentException("El manifiesto corresponde a otra plataforma o arquitectura."))
        }
        if (manifest.canal.isNotBlank() && manifest.canal != EXPECTED_CHANNEL) {
            return Result.failure(IllegalArgumentException("Canal no compatible: ${manifest.canal}"))
        }
        val remoteVersionCode = manifest.versionCode
            ?: return Result.failure(IllegalArgumentException("Falta version_code en el manifiesto Android."))
        if (remoteVersionCode <= installedVersionCode) {
            return Result.failure(NoUpdateAvailableException("El version_code remoto no supera al instalado."))
        }
        if (!SHA256_REGEX.matches(manifest.sha256)) {
            return Result.failure(IllegalArgumentException("El SHA-256 del manifiesto tiene formato inválido."))
        }
        if (manifest.tamano <= 0L || manifest.archivo.isBlank()) {
            return Result.failure(IllegalArgumentException("Archivo o tamaño inválido en el manifiesto."))
        }

        val apkAsset = release.assets.firstOrNull { it.name == manifest.archivo }
            ?: return Result.failure(IllegalArgumentException("El APK «${manifest.archivo}» no existe en la release."))
        if (apkAsset.size != manifest.tamano) {
            return Result.failure(IllegalArgumentException("El tamaño del APK en GitHub no coincide con el manifiesto."))
        }

        val expectedPrefix = allowedDownloadPrefix(release.tagName)
        if (!apkAsset.browserDownloadUrl.startsWith(expectedPrefix)) {
            return Result.failure(IllegalArgumentException("La URL de descarga no pertenece a $REPO_OWNER/$REPO_NAME."))
        }

        val safeReleaseUrl = release.htmlUrl
            ?.takeIf { isAllowedReleasePageUrl(it) }
            ?: "$RELEASES_PAGE_URL/tag/${release.tagName}"

        val clippedNotes = (release.body ?: "").trim().take(MAX_NOTES_CHARS)
        val dateIso = manifest.fecha.ifBlank { release.publishedAt.orEmpty() }

        return Result.success(
            ValidatedUpdate(
                version = manifestSemVer.canonical,
                versionCode = remoteVersionCode,
                tag = release.tagName,
                buildNumber = manifest.compilacion,
                commit = manifest.commit,
                publishedAtIso = dateIso,
                fileName = manifest.archivo,
                sizeBytes = manifest.tamano,
                sha256 = manifest.sha256.lowercase(),
                downloadUrl = apkAsset.browserDownloadUrl,
                releaseUrl = safeReleaseUrl,
                changelogMarkdown = clippedNotes
            )
        )
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(64 * 1024)
            var read = input.read(buf)
            while (read != -1) {
                digest.update(buf, 0, read)
                read = input.read(buf)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun verifyDownloadedFile(
        file: File,
        expectedSize: Long,
        expectedSha256: String
    ): Result<Unit> {
        if (!file.isFile) {
            return Result.failure(IllegalStateException("El archivo descargado no existe."))
        }
        if (file.length() != expectedSize) {
            runCatching { file.delete() }
            return Result.failure(
                IllegalStateException(
                    "El tamaño del APK descargado (${file.length()} B) no coincide con el manifiesto ($expectedSize B). Se ha borrado el archivo."
                )
            )
        }
        val actualHash = runCatching { computeSha256(file) }.getOrElse { err ->
            runCatching { file.delete() }
            return Result.failure(IllegalStateException("Error calculando SHA-256: ${err.message}"))
        }
        if (!actualHash.equals(expectedSha256, ignoreCase = true)) {
            runCatching { file.delete() }
            return Result.failure(
                IllegalStateException("La suma SHA-256 del APK descargado no coincide. Se ha borrado por seguridad.")
            )
        }
        return Result.success(Unit)
    }
}

class NoUpdateAvailableException(message: String) : Exception(message)
