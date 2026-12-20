package com.example.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.local.PromptTemplateEntity
import com.example.designsystem.InkBadge
import com.example.designsystem.InkCard
import com.example.designsystem.InkDialog
import com.example.designsystem.InkIconButton
import com.example.designsystem.InkPageHeader
import com.example.designsystem.InkTextField
import com.example.designsystem.InkTheme

@Composable
fun PromptsManagerScreen(
    templates: List<PromptTemplateEntity>,
    onSaveTemplate: (PromptTemplateEntity) -> Unit,
    onDuplicateTemplate: (PromptTemplateEntity) -> Unit,
    onDeleteTemplate: (PromptTemplateEntity) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    BackHandler(onBack = onBack)

    val spacing = InkTheme.spacing
    var editingTemplate by remember { mutableStateOf<PromptTemplateEntity?>(null) }

    Column(modifier = modifier.fillMaxSize()) {
        InkPageHeader(
            title = "Plantillas de Prompts",
            onBackClick = onBack,
            trailing = {
                InkIconButton(
                    icon = Icons.Rounded.Add,
                    contentDescription = "Crear plantilla",
                    inverted = true,
                    onClick = {
                        editingTemplate = PromptTemplateEntity(
                            name = "",
                            description = "",
                            systemInstruction = "Eres un asistente analítico conciso. Responde en español en Markdown limpio.",
                            userPromptBody = "Analiza la siguiente transcripción:\n\n{{TRANSCRIPCION}}",
                            isBuiltIn = false
                        )
                    },
                    modifier = Modifier.testTag("prompts_add_button")
                )
            }
        )

        LazyColumn(
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = spacing.screenHorizontal, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(templates, key = { it.id }) { tpl ->
                InkCard(contentPadding = 14.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = tpl.name,
                                    style = InkTheme.typography.title.copy(fontWeight = FontWeight.Bold)
                                )
                                if (tpl.isBuiltIn) {
                                    InkBadge(text = "BASE", inverted = false)
                                }
                            }
                            if (tpl.description.isNotBlank()) {
                                Spacer(modifier = Modifier.height(2.dp))
                                Text(text = tpl.description, style = InkTheme.typography.subtitle)
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = tpl.userPromptBody,
                        style = InkTheme.typography.caption,
                        maxLines = 3
                    )

                    Spacer(modifier = Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End
                    ) {
                        InkIconButton(
                            icon = Icons.Rounded.ContentCopy,
                            contentDescription = "Duplicar plantilla",
                            bordered = false,
                            onClick = { onDuplicateTemplate(tpl) }
                        )
                        InkIconButton(
                            icon = Icons.Rounded.Edit,
                            contentDescription = "Editar plantilla",
                            bordered = false,
                            onClick = { editingTemplate = tpl }
                        )
                        InkIconButton(
                            icon = Icons.Rounded.DeleteOutline,
                            contentDescription = "Eliminar plantilla",
                            bordered = false,
                            onClick = { onDeleteTemplate(tpl) }
                        )
                    }
                }
            }
        }
    }

    editingTemplate?.let { draft ->
        var name by remember(draft.id) { mutableStateOf(draft.name) }
        var desc by remember(draft.id) { mutableStateOf(draft.description) }
        var sys by remember(draft.id) { mutableStateOf(draft.systemInstruction) }
        var body by remember(draft.id) { mutableStateOf(draft.userPromptBody) }

        InkDialog(
            title = if (draft.id == 0L) "Nueva plantilla" else "Editar plantilla",
            onDismissRequest = { editingTemplate = null },
            dismissText = "Cancelar",
            confirmText = "Guardar",
            onConfirm = {
                if (name.isNotBlank() && body.isNotBlank()) {
                    onSaveTemplate(
                        draft.copy(
                            name = name.trim(),
                            description = desc.trim(),
                            systemInstruction = sys.trim(),
                            userPromptBody = body.trim()
                        )
                    )
                    editingTemplate = null
                }
            }
        ) {
            InkTextField(
                value = name,
                onValueChange = { name = it },
                label = "Nombre",
                placeholder = "ej. Acta de reunión"
            )
            Spacer(modifier = Modifier.height(8.dp))
            InkTextField(
                value = desc,
                onValueChange = { desc = it },
                label = "Descripción breve"
            )
            Spacer(modifier = Modifier.height(8.dp))
            InkTextField(
                value = sys,
                onValueChange = { sys = it },
                label = "Instrucción de sistema",
                singleLine = false,
                minLines = 2,
                maxLines = 4
            )
            Spacer(modifier = Modifier.height(8.dp))
            InkTextField(
                value = body,
                onValueChange = { body = it },
                label = "Prompt (usa {{TRANSCRIPCION}})",
                singleLine = false,
                minLines = 3,
                maxLines = 6
            )
        }
    }
}
