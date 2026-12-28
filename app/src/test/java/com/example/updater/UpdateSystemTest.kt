package com.example.updater

import com.example.ui.formatSpanishReleaseDate
import com.example.ui.formatSpanishSize
import com.example.ui.parseInlineMarkdown
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class UpdateSystemTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    // --- SemVer ---

    @Test
    fun semVerOrdersCoreAndPrereleasesCorrectly() {
        val ordered = listOf(
            "0.7.0",
            "1.0.0-alpha",
            "1.0.0-alpha.1",
            "1.0.0-alpha.beta",
            "1.0.0-beta",
            "1.0.0-beta.2",
            "1.0.0-beta.11",
            "1.0.0-rc.1",
            "1.0.0",
            "1.0.1",
            "1.1.0",
            "2.0.0"
        ).map { SemVer.parse(it)!! }

        for (i in 0 until ordered.lastIndex) {
            assertTrue(
                "${ordered[i]} debe ser menor que ${ordered[i + 1]}",
                ordered[i] < ordered[i + 1]
            )
        }
        assertEquals(SemVer.parse("v1.1.0"), SemVer.parse("1.1.0"))
    }

    @Test
    fun semVerRejectsInvalidStrings() {
        listOf("", "latest", "1.0", "01.0.0", "1.0.0-01", "1.0.0-").forEach { bad ->
            assertNull("Debe rechazar «$bad»", SemVer.parse(bad))
        }
    }

    // --- Validación de release y manifiesto ---

    private val validSha = "a".repeat(64)

    private fun sampleRelease(
        tag: String = "v1.1.0",
        draft: Boolean = false,
        prerelease: Boolean = false,
        apkName: String = "DOCRecorder-1.1.0-android-arm64.apk",
        apkSize: Long = 10_695_475L,
        apkUrl: String = "https://github.com/daviddoc/DOCRecorder/releases/download/$tag/$apkName",
        body: String = "### Nuevas funcionalidades\n- Exportar **WAV** y `SHA-256`"
    ) = GitHubReleaseDto(
        tagName = tag,
        name = "DOCRecorder 1.1.0",
        body = body,
        draft = draft,
        prerelease = prerelease,
        publishedAt = "2026-12-26T19:33:37Z",
        htmlUrl = "https://github.com/daviddoc/DOCRecorder/releases/tag/$tag",
        assets = listOf(
            GitHubAssetDto(
                name = UpdateValidator.MANIFEST_ASSET_NAME,
                size = 512L,
                browserDownloadUrl = "https://github.com/daviddoc/DOCRecorder/releases/download/$tag/${UpdateValidator.MANIFEST_ASSET_NAME}"
            ),
            GitHubAssetDto(
                name = apkName,
                size = apkSize,
                browserDownloadUrl = apkUrl
            )
        )
    )

    private fun sampleManifest(
        version: String = "1.1.0",
        tag: String = "v1.1.0",
        plataforma: String = "android",
        arquitectura: String = "arm64",
        archivo: String = "DOCRecorder-1.1.0-android-arm64.apk",
        tamano: Long = 10_695_475L,
        sha256: String = validSha,
        versionCode: Int? = 1_010_000
    ) = UpdateManifestDto(
        version = version,
        compilacion = 5,
        commit = "d37286a",
        fecha = "2026-12-26T19:33:37Z",
        plataforma = plataforma,
        arquitectura = arquitectura,
        canal = "estable",
        archivo = archivo,
        tamano = tamano,
        sha256 = sha256,
        tag = tag,
        versionCode = versionCode
    )

    @Test
    fun validReleaseAndManifestSucceeds() {
        val result = UpdateValidator.validateManifest(
            release = sampleRelease(),
            manifest = sampleManifest(),
            installedVersion = "1.0.0",
            installedVersionCode = 1_000_000
        )
        assertTrue(result.isSuccess)
        val upd = result.getOrThrow()
        assertEquals("1.1.0", upd.version)
        assertEquals(1_010_000, upd.versionCode)
        assertEquals("v1.1.0", upd.tag)
        assertEquals(10_695_475L, upd.sizeBytes)
        assertEquals(validSha, upd.sha256)
    }

    @Test
    fun rejectsDraftAndPrerelease() {
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(draft = true),
                sampleManifest(),
                "1.0.0",
                1_000_000
            ).isFailure
        )
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(prerelease = true),
                sampleManifest(),
                "1.0.0",
                1_000_000
            ).isFailure
        )
    }

    @Test
    fun rejectsTagVersionMismatchAndOtherPlatform() {
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(tag = "v1.1.0"),
                sampleManifest(version = "1.2.0", tag = "v1.2.0"),
                "1.0.0",
                1_000_000
            ).isFailure
        )
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(),
                sampleManifest(plataforma = "windows", arquitectura = "x64"),
                "1.0.0",
                1_000_000
            ).isFailure
        )
    }

    @Test
    fun rejectsWrongSizeWrongHostMalformedShaAndLowerVersionCode() {
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(apkSize = 999L),
                sampleManifest(tamano = 10_695_475L),
                "1.0.0",
                1_000_000
            ).isFailure
        )
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(apkUrl = "https://otro-servidor.example/DOCRecorder-1.1.0-android-arm64.apk"),
                sampleManifest(),
                "1.0.0",
                1_000_000
            ).isFailure
        )
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(),
                sampleManifest(sha256 = "zzzz-no-es-sha"),
                "1.0.0",
                1_000_000
            ).isFailure
        )
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(),
                sampleManifest(versionCode = 1_000_000),
                "1.0.0",
                1_000_000
            ).isFailure
        )
        assertTrue(
            UpdateValidator.validateManifest(
                sampleRelease(),
                sampleManifest(versionCode = null),
                "1.0.0",
                1_000_000
            ).isFailure
        )
    }

    @Test
    fun clipsOversizedReleaseNotesToLimit() {
        val hugeBody = "A".repeat(12_000)
        val upd = UpdateValidator.validateManifest(
            sampleRelease(body = hugeBody),
            sampleManifest(),
            "1.0.0",
            1_000_000
        ).getOrThrow()
        assertEquals(UpdateValidator.MAX_NOTES_CHARS, upd.changelogMarkdown.length)
    }

    // --- Comprobación de descarga (tamaño + SHA-256 + borrado si falla) ---

    @Test
    fun verifyDownloadedFileAcceptsValidAndDeletesCorrupted() {
        val payload = "DOCRecorder-APK-payload-test".toByteArray()
        val okFile: File = tempFolder.newFile("ok.apk")
        okFile.writeBytes(payload)
        val expectedHash = UpdateValidator.computeSha256(okFile)

        assertTrue(
            UpdateValidator.verifyDownloadedFile(okFile, payload.size.toLong(), expectedHash).isSuccess
        )
        assertTrue(okFile.exists())

        // Tamaño incorrecto -> falla y borra el archivo
        val badSizeFile: File = tempFolder.newFile("bad_size.apk")
        badSizeFile.writeBytes(payload)
        assertTrue(
            UpdateValidator.verifyDownloadedFile(badSizeFile, payload.size.toLong() + 10L, expectedHash).isFailure
        )
        assertFalse("Debe borrar el archivo si el tamaño no coincide", badSizeFile.exists())

        // SHA-256 incorrecto -> falla y borra el archivo
        val badHashFile: File = tempFolder.newFile("bad_hash.apk")
        badHashFile.writeBytes(payload)
        assertTrue(
            UpdateValidator.verifyDownloadedFile(badHashFile, payload.size.toLong(), "0".repeat(64)).isFailure
        )
        assertFalse("Debe borrar el archivo si el SHA-256 no coincide", badHashFile.exists())
    }

    // --- Formato español de interfaz y Markdown seguro ---

    @Test
    fun formatsSpanishReleaseMetadataAndInlineMarkdown() {
        assertEquals("26 de diciembre de 2026", formatSpanishReleaseDate("2026-12-26T19:33:37Z"))
        assertEquals("10,2 MB", formatSpanishSize(10_695_475L))

        val styled = parseInlineMarkdown("Usa **Ajustes** y `SHA-256`")
        assertNotNull(styled)
        assertEquals("Usa Ajustes y SHA-256", styled.text)
        assertTrue(styled.spanStyles.size >= 2)
    }
}
