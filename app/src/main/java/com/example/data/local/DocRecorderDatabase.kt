package com.example.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        RecordingEntity::class,
        TranscriptSegmentEntity::class,
        SummaryEntity::class,
        PromptTemplateEntity::class,
        LocalModelEntity::class
    ],
    version = 1,
    exportSchema = false
)
abstract class DocRecorderDatabase : RoomDatabase() {
    abstract fun recordingDao(): RecordingDao
    abstract fun transcriptDao(): TranscriptDao
    abstract fun summaryDao(): SummaryDao
    abstract fun promptTemplateDao(): PromptTemplateDao
    abstract fun localModelDao(): LocalModelDao

    companion object {
        @Volatile
        private var INSTANCE: DocRecorderDatabase? = null

        fun getInstance(context: Context): DocRecorderDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    DocRecorderDatabase::class.java,
                    "docrecorder.db"
                ).build().also { INSTANCE = it }
            }
        }

        val defaultPromptTemplates: List<PromptTemplateEntity> = listOf(
            PromptTemplateEntity(
                name = "Resumen detallado",
                description = "Síntesis estructurada con contexto, argumentos principales y conclusiones.",
                systemInstruction = "Eres un analista editorial preciso. Responde siempre en español claro y en formato Markdown limpio sin inventar información.",
                userPromptBody = "Redacta un resumen detallado y bien estructurado de la siguiente transcripción, destacando el contexto, las ideas desarrolladas y las conclusiones finales:\n\n{{TRANSCRIPCION}}",
                isBuiltIn = true
            ),
            PromptTemplateEntity(
                name = "Puntos principales",
                description = "Lista directa en viñetas con las claves esenciales para lectura rápida.",
                systemInstruction = "Eres un editor conciso. Extrae solo hechos e ideas clave en viñetas breves en español.",
                userPromptBody = "Extrae entre 5 y 10 puntos principales de la siguiente transcripción en formato de lista con viñetas claras:\n\n{{TRANSCRIPCION}}",
                isBuiltIn = true
            ),
            PromptTemplateEntity(
                name = "Solo estructura / Esquema",
                description = "Índice jerárquico por temas y subtemas tratados durante la sesión.",
                systemInstruction = "Eres un arquitecto de contenidos. Devuelve únicamente un esquema jerárquico limpio en Markdown.",
                userPromptBody = "Organiza el contenido de esta transcripción en un esquema jerárquico por bloques temáticos (títulos y subtítulos) sin texto introductorio:\n\n{{TRANSCRIPCION}}",
                isBuiltIn = true
            ),
            PromptTemplateEntity(
                name = "Acciones y tareas",
                description = "Extrae compromisos, responsables, fechas y próximos pasos accionables.",
                systemInstruction = "Eres un gestor de proyectos riguroso. Identifica tareas concretas, responsables si se mencionan y plazos.",
                userPromptBody = "Lista todas las decisiones, acciones pendientes y próximos pasos que aparecen en esta transcripción usando casillas de verificación `- [ ]`:\n\n{{TRANSCRIPCION}}",
                isBuiltIn = true
            )
        )
    }
}
