# DOCRecorder

Grabadora de audio local para Android centrada en la privacidad, con transcripción y resúmenes 100 % en el dispositivo (`sherpa-onnx` + `llama.cpp`) e interfaz monocromática de alto contraste.

- **Versión actual:** `1.0.0`
- **Plataforma:** Android (ARM64, Android 7.0+ / API 24+)
- **Registro de cambios:** consulta [`CHANGELOG.md`](CHANGELOG.md)

## Características principales

- Grabación de audio local en WAV (16 kHz / 48 kHz, Mono / Estéreo) o M4A (AAC) con modos preconfigurados, ganancia manual y filtro paso alto.
- Importación de archivos externos de audio y vídeo desde **Biblioteca**, el menú **Compartir** de Android o **Abrir con…**.
- Transcripción local con `sherpa-onnx` (Parakeet Ultra/TDT, Cohere Transcribe 2.0, NVIDIA Canary 180M Flash, Whisper) y resúmenes locales con modelos `.gguf` (`llama.cpp`).
- Exportación a **audio WAV sin pérdida** y a **documento Markdown (`.md`)** con marcas de tiempo y resúmenes.

## Actualizaciones

DOCRecorder utiliza un sistema de **versiones numeradas en GitHub Releases** (`vX.Y.Z`, canal único estable) sobre el repositorio público [`daviddoc/DOCRecorder`](https://github.com/daviddoc/DOCRecorder/releases).

### Qué hace la aplicación en Android

- Comprueba automáticamente `https://api.github.com/repos/daviddoc/DOCRecorder/releases/latest` al abrir la aplicación (como máximo una vez cada 5 minutos, salvo que esté activo el **Modo estrictamente offline** o se trate de una compilación local).
- También puedes comprobar manualmente desde **Ajustes → Actualizaciones → Buscar actualizaciones**.
- **Nunca se actualiza sin tu confirmación.** Cuando hay una versión superior (comparación SemVer real y `version_code` mayor que el instalado), muestra una barra discreta («Versión X disponible») con el botón **Descargar**, además de la fecha, tamaño y notas completas en **Ajustes → Actualizaciones**.
- Valida estrictamente el manifiesto JSON de la release (etiqueta, plataforma `android`, arquitectura `arm64`, nombre de archivo, tamaño exacto, prefijo de URL `https://github.com/daviddoc/DOCRecorder/releases/download/<tag>/`, formato de `sha256` de 64 hexadecimales y `version_code`).
- Descarga el APK en el almacenamiento privado de la app (`getExternalFilesDir/updates`) mediante **`DownloadManager`** (sin permisos de almacenamiento), comprueba el tamaño y el **SHA-256** antes de instalar (borrándolo si no coincide) y abre el instalador del sistema con `FileProvider` (`REQUEST_INSTALL_PACKAGES`).
- Los datos del usuario, grabaciones, modelos y ajustes no se tocan nunca al actualizar.

### Archivos publicados en cada release

Cada versión numerada `vX.Y.Z` incluye:

| Plataforma | Binario | Manifiesto |
|---|---|---|
| Android (ARM64) | `DOCRecorder-X.Y.Z-android-arm64.apk` | `DOCRecorder-android-arm64.json` |

### Firma del APK

Para poder actualizar sobre instalaciones previas sin desinstalar la app, el APK de release debe firmarse siempre con la misma clave. Configura en **GitHub → Settings → Secrets and variables → Actions** los secretos:

- `KEYSTORE_BASE64`: archivo `.jks` codificado en Base64 (con alias `upload`).
- `STORE_PASSWORD`: contraseña del keystore.
- `KEY_PASSWORD`: contraseña de la clave `upload`.

### Transición desde la antigua rolling release (`latest`)

Las instalaciones anteriores consultaban la etiqueta `latest` (`DOCRecorder-release.apk` + `version.json`). Durante la transición, al publicar una versión numerada, el flujo marca la release `latest` como prerelease (`--prerelease --latest=false`) y sube a ella el APK nuevo con el nombre antiguo y un `version.json` con `versionCode: 1000000` para que las instalaciones antiguas reciban un último aviso (mostrarán «compilación 1000000») y salten al nuevo sistema. Cuando todos tus dispositivos estén actualizados, puedes borrar la release `latest` en GitHub y retirar el paso de transición.

## Publicar una versión

1. **Prepara las notas en `CHANGELOG.md`:** añade tus cambios bajo `## [Sin publicar]` usando los apartados *Nuevas funcionalidades*, *Mejoras*, *Correcciones de errores* y/o *Problemas conocidos*. Haz commit y push en `main` (subir a `main` no compila ni publica nada).
2. **Comprueba que compila en `main`:** en GitHub → **Actions → Compilar Android**, lanza el flujo manualmente sobre `main` (*Run workflow*) y espera a que termine en verde (pasa las pruebas unitarias y genera un artefacto de prueba sin publicar).
3. **Publica la versión:** en GitHub → **Actions → Publicar versión**, lanza el flujo manualmente eligiendo `tipo` (`parche`, `menor` o `mayor`). El flujo:
   - Sube la versión en `version.properties`, actualiza el README y mueve `## [Sin publicar]` a `## [X.Y.Z] - fecha` en `CHANGELOG.md`.
   - Crea el commit «Versión X.Y.Z», la etiqueta anotada `vX.Y.Z` y una release en **borrador**.
   - Compila el APK desde la etiqueta exacta (`DOC_COMMIT` real) y sube binario + manifiesto JSON.
   - Comprueba que todos los archivos están presentes, publica la release como `latest` y, si existe la antigua release `latest`, aplica la transición.
4. **Si algo falla:** la release queda en borrador y ninguna app la ve.
   - Si es un fallo pasajero de red o de Actions, pulsa **Re-run failed jobs** (nunca relances el flujo completo, ya que subiría otra versión).
   - Si es un fallo de código, arréglalo en `main`, publica un nuevo parche y borra el borrador fallido en GitHub (sin mover nunca etiquetas).
5. **Sincroniza tu copia local:** tras publicar, ejecuta `git pull` para traer el commit «Versión X.Y.Z» creado por Actions.
