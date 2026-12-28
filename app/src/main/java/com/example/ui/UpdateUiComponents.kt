package com.example.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.example.designsystem.DocFonts
import com.example.designsystem.InkCard
import com.example.designsystem.InkIconButton
import com.example.designsystem.InkPrimaryButton
import com.example.designsystem.InkTheme
import com.example.updater.UpdateStatus
import com.example.updater.ValidatedUpdate
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

fun formatSpanishReleaseDate(isoDate: String): String {
    if (isoDate.isBlank()) return ""
    val patterns = listOf(
        "yyyy-MM-dd'T'HH:mm:ss'Z'",
        "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
        "yyyy-MM-dd"
    )
    val esLocale = Locale("es", "ES")
    val outFormat = SimpleDateFormat("d 'de' MMMM 'de' yyyy", esLocale)
    for (pattern in patterns) {
        val parsed = runCatching {
            SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }.parse(isoDate.trim())
        }.getOrNull()
        if (parsed != null) {
            return outFormat.format(parsed)
        }
    }
    return isoDate.take(10)
}

fun formatSpanishSize(bytes: Long): String {
    val esLocale = Locale("es", "ES")
    return when {
        bytes >= 1024L * 1024L -> String.format(esLocale, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(esLocale, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

/**
 * Renders lightweight release notes Markdown safely (headings, bullet lists, **bold**, `code`)
 * using plain Compose AnnotatedString (no HTML interpretation).
 */
@Composable
fun SimpleMarkdownNotes(
    markdown: String,
    modifier: Modifier = Modifier
) {
    val colors = InkTheme.colors
    val lines = markdown.trim().lines()

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (rawLine in lines) {
            val line = rawLine.trimEnd()
            val trimmed = line.trim()
            if (trimmed.isEmpty()) {
                Spacer(modifier = Modifier.height(2.dp))
                continue
            }

            when {
                trimmed.startsWith("### ") -> {
                    Text(
                        text = parseInlineMarkdown(trimmed.removePrefix("### ").trim()),
                        style = InkTheme.typography.subtitle.copy(fontWeight = FontWeight.Bold),
                        color = colors.ink,
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                trimmed.startsWith("## ") -> {
                    Text(
                        text = parseInlineMarkdown(trimmed.removePrefix("## ").trim()),
                        style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                        color = colors.ink,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                trimmed.startsWith("# ") -> {
                    Text(
                        text = parseInlineMarkdown(trimmed.removePrefix("# ").trim()),
                        style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                        color = colors.ink,
                        modifier = Modifier.padding(top = 6.dp)
                    )
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                    val content = trimmed.drop(2).trim()
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = "•",
                            style = InkTheme.typography.body,
                            color = colors.ink
                        )
                        Text(
                            text = parseInlineMarkdown(content),
                            style = InkTheme.typography.body,
                            color = colors.inkSecondary,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                else -> {
                    Text(
                        text = parseInlineMarkdown(trimmed),
                        style = InkTheme.typography.body,
                        color = colors.inkSecondary
                    )
                }
            }
        }
    }
}

internal fun parseInlineMarkdown(text: String): AnnotatedString = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        if (text.startsWith("**", i)) {
            val end = text.indexOf("**", i + 2)
            if (end > i + 2) {
                withStyle(SpanStyle(fontWeight = FontWeight.Bold)) {
                    append(text.substring(i + 2, end))
                }
                i = end + 2
                continue
            }
        }
        if (text[i] == '`') {
            val end = text.indexOf('`', i + 1)
            if (end > i + 1) {
                withStyle(SpanStyle(fontFamily = DocFonts.Mono, fontWeight = FontWeight.Medium)) {
                    append(text.substring(i + 1, end))
                }
                i = end + 1
                continue
            }
        }
        append(text[i])
        i++
    }
}

/**
 * Discrete monochrome bar shown at the bottom when a newer verified version is available
 * or while downloading / verifying / ready to install.
 */
@Composable
fun UpdateDiscreteBar(
    status: UpdateStatus,
    onDownload: (ValidatedUpdate) -> Unit,
    onInstall: (File) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = InkTheme.colors

    when (status) {
        is UpdateStatus.UpdateAvailable -> {
            if (status.bannerDismissed) return
            InkCard(
                modifier = modifier.testTag("update_available_bar"),
                emphasized = true,
                contentPadding = 12.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Versión ${status.update.version} disponible",
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                            color = colors.ink
                        )
                        Text(
                            text = formatSpanishSize(status.update.sizeBytes),
                            style = InkTheme.typography.caption.copy(fontFamily = DocFonts.Mono),
                            color = colors.inkMuted
                        )
                    }
                    InkPrimaryButton(
                        text = "Descargar",
                        icon = Icons.Rounded.Download,
                        onClick = { onDownload(status.update) },
                        modifier = Modifier.testTag("update_bar_download_button")
                    )
                    InkIconButton(
                        icon = Icons.Rounded.Close,
                        contentDescription = "Cerrar aviso de actualización",
                        bordered = false,
                        onClick = onDismiss,
                        modifier = Modifier.testTag("update_bar_dismiss_button")
                    )
                }
            }
        }
        is UpdateStatus.Downloading -> {
            InkCard(
                modifier = modifier.testTag("update_downloading_bar"),
                emphasized = true,
                contentPadding = 12.dp
            ) {
                Text(
                    text = "Descargando la versión ${status.update.version}… ${status.percent} %",
                    style = InkTheme.typography.subtitle.copy(
                        fontFamily = DocFonts.Mono,
                        fontWeight = FontWeight.Bold
                    ),
                    color = colors.ink
                )
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (status.percent / 100f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.ink,
                    trackColor = colors.hairline
                )
            }
        }
        is UpdateStatus.Verifying -> {
            InkCard(
                modifier = modifier.testTag("update_verifying_bar"),
                emphasized = true,
                contentPadding = 12.dp
            ) {
                Text(
                    text = "Comprobando…",
                    style = InkTheme.typography.subtitle.copy(fontWeight = FontWeight.Bold),
                    color = colors.ink
                )
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = colors.ink,
                    trackColor = colors.hairline
                )
            }
        }
        is UpdateStatus.ReadyToInstall -> {
            InkCard(
                modifier = modifier.testTag("update_ready_bar"),
                emphasized = true,
                contentPadding = 12.dp
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Versión ${status.update.version} comprobada",
                            style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                            color = colors.ink
                        )
                        Text(
                            text = if (status.needsInstallPermission) {
                                "Permite instalar aplicaciones desconocidas y pulsa Instalar."
                            } else {
                                "SHA-256 verificado. Lista para instalar."
                            },
                            style = InkTheme.typography.caption,
                            color = colors.inkSecondary
                        )
                    }
                    Spacer(modifier = Modifier.width(4.dp))
                    InkPrimaryButton(
                        text = "Instalar",
                        icon = Icons.Rounded.InstallMobile,
                        onClick = { onInstall(status.apkFile) },
                        modifier = Modifier.testTag("update_bar_install_button")
                    )
                }
            }
        }
        else -> Unit
    }
}
