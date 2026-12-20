package com.example.ui

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MicNone
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.local.RecordingListItem
import com.example.data.repository.DocRecorderRepository
import com.example.designsystem.DocFonts
import com.example.designsystem.InkBadge
import com.example.designsystem.InkCard
import com.example.designsystem.InkEmptyState
import com.example.designsystem.InkFilterChip
import com.example.designsystem.InkIconButton
import com.example.designsystem.InkOutlinedButton
import com.example.designsystem.InkPageHeader
import com.example.designsystem.InkSearchBar
import com.example.designsystem.InkTheme
import com.example.domain.AudioFormatProfile
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun LibraryScreen(
    recordings: List<RecordingListItem>,
    searchQuery: String,
    activeFilter: LibraryFilter,
    onSearchQueryChange: (String) -> Unit,
    onSelectFilter: (LibraryFilter) -> Unit,
    onOpenRecording: (Long) -> Unit,
    onImportMediaUri: (Uri) -> Unit,
    onGoToStudio: () -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = InkTheme.spacing
    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) onImportMediaUri(uri)
    }

    Column(modifier = modifier.fillMaxSize()) {
        InkPageHeader(
            title = "Biblioteca",
            trailing = {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    InkIconButton(
                        icon = Icons.Rounded.UploadFile,
                        contentDescription = "Importar audio o vídeo",
                        onClick = { mediaPicker.launch(arrayOf("audio/*", "video/*")) },
                        modifier = Modifier.testTag("library_import_media_button")
                    )
                    InkBadge(text = "${recordings.size}", inverted = false)
                }
            }
        )

        InkSearchBar(
            query = searchQuery,
            onQueryChange = onSearchQueryChange,
            placeholder = "Buscar en títulos, transcripciones y resúmenes…",
            clearContentDescription = "Limpiar búsqueda",
            modifier = Modifier
                .padding(horizontal = spacing.screenHorizontal, vertical = 6.dp)
                .testTag("library_search_bar")
        )

        LazyRow(
            contentPadding = PaddingValues(horizontal = spacing.screenHorizontal, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(LibraryFilter.entries) { filter ->
                InkFilterChip(
                    label = filter.label,
                    selected = filter == activeFilter,
                    onClick = { onSelectFilter(filter) },
                    modifier = Modifier.testTag("library_filter_${filter.name}")
                )
            }
        }

        if (recordings.isEmpty()) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                InkEmptyState(
                    icon = Icons.Rounded.MicNone,
                    title = if (searchQuery.isBlank()) "Sin grabaciones aún" else "Sin resultados",
                    subtitle = if (searchQuery.isBlank()) {
                        "Graba en Estudio o importa un archivo de audio o vídeo para transcribirlo en local."
                    } else {
                        "Prueba con otra palabra clave o cambia el filtro activo."
                    },
                    actionLabel = if (searchQuery.isBlank()) "Ir al Estudio" else null,
                    onActionClick = if (searchQuery.isBlank()) onGoToStudio else null,
                    modifier = Modifier.weight(1f)
                )
                if (searchQuery.isBlank()) {
                    InkOutlinedButton(
                        text = "Importar audio o vídeo",
                        icon = Icons.Rounded.UploadFile,
                        onClick = { mediaPicker.launch(arrayOf("audio/*", "video/*")) },
                        modifier = Modifier
                            .padding(bottom = 24.dp)
                            .testTag("library_empty_import_button")
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f),
                contentPadding = PaddingValues(
                    horizontal = spacing.screenHorizontal,
                    vertical = 8.dp
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items(recordings, key = { it.id }) { item ->
                    RecordingCard(
                        item = item,
                        onClick = { onOpenRecording(item.id) }
                    )
                }
            }
        }
    }
}

@Composable
private fun RecordingCard(
    item: RecordingListItem,
    onClick: () -> Unit
) {
    val colors = InkTheme.colors
    val format = AudioFormatProfile.fromNameOrDefault(item.audioFormat)
    val dateLabel = SimpleDateFormat("dd MMM yyyy · HH:mm", Locale.getDefault())
        .format(Date(item.createdAt))

    InkCard(
        modifier = Modifier.testTag("recording_card_${item.id}"),
        onClick = onClick,
        contentPadding = 14.dp
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = item.title,
                style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = DocRecorderRepository.formatDurationMs(item.durationMs),
                style = InkTheme.typography.body.copy(
                    fontFamily = DocFonts.Mono,
                    fontWeight = FontWeight.Bold
                ),
                color = colors.ink
            )
        }

        Spacer(modifier = Modifier.height(4.dp))

        Text(
            text = "$dateLabel · ${item.inputDeviceName} · ${DocRecorderRepository.formatFileSize(item.fileSizeBytes)}",
            style = InkTheme.typography.caption,
            color = colors.inkMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )

        Spacer(modifier = Modifier.height(8.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            InkBadge(text = format.shortBadge, inverted = false)
            if (item.transcriptionStatus == "COMPLETED") {
                InkBadge(text = "TRANSCRITA", inverted = true)
            }
            if (item.summaryCount > 0) {
                InkBadge(text = "${item.summaryCount} RES.", inverted = true)
            }
        }

        if (!item.transcriptPreview.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = item.transcriptPreview,
                style = InkTheme.typography.subtitle,
                color = colors.inkSecondary,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}
