# Registro de cambios

Todos los cambios notables de **DOCRecorder** se documentan en este archivo.
El formato sigue [Keep a Changelog](https://keepachangelog.com/es-ES/1.1.0/) y las versiones siguen [Versionado Semántico](https://semver.org/lang/es/).

## [Sin publicar]

### Nuevas funcionalidades
- Sistema de actualizaciones numeradas desde GitHub Releases con verificación de tamaño y SHA-256, descarga mediante `DownloadManager` y notas de cada versión en **Ajustes → Actualizaciones**.
- Importación de archivos de audio (`.mp3`, `.m4a`, `.wav`, `.ogg`, `.opus`, `.flac`, `.aac`) y vídeo (`.mp4`, `.mkv`, `.mov`, `.webm`, `.3gp`) desde **Biblioteca**, el menú **Compartir** de Android (*Transcribir con DOCRecorder*) y **Abrir con…**.
- Exportación de cualquier grabación a audio **WAV PCM 16-bit** desde el botón **Exportar** o la pestaña **Audio**.

### Mejoras
- Nuevo icono adaptativo monocromático de Android con marco DOC y capa monocromática para iconos temáticos de Android 13+.
- Soporte para modelos locales recientes de transcripción (`Parakeet Ultra 0.6B`, `Cohere Transcribe 2.0 Nano`, `Cohere Transcribe 2.0`, `NVIDIA Canary 180M Flash`, `Whisper Large-v3-Turbo`) junto con resúmenes LLM `.gguf`.
- Transición automática desde la antigua release continua (`latest`) hacia las versiones numeradas (`vX.Y.Z`).

### Correcciones de errores
- Evita clasificar modelos LLM `.gguf` importados dentro de la lista de transcripción.
- Corrige etiquetas cortadas en la barra de navegación inferior y esquinas recortadas en los paneles emergentes.

## [1.0.0] - 2026-12-20

### Nuevas funcionalidades
- Grabación local de alta fidelidad (WAV 16 kHz/48 kHz Mono/Estéreo y M4A AAC) con modos guiados, selector de micrófono físico, ganancia y filtro paso alto.
- Transcripción y resúmenes 100 % locales en dispositivo mediante `sherpa-onnx` y `llama.cpp` con biblioteca de grabaciones, edición de segmentos y exportación a Markdown.
