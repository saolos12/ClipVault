# ClipVault

Aplicación Android nativa (Kotlin + Jetpack Compose + Material 3) de uso personal para descargar videos **MP4** y audios **MP3** en máxima calidad desde enlaces públicos de **YouTube** (incluye Shorts, YouTube Music y playlists) y **TikTok** (con modo **sin marca de agua** activado por defecto), ejecutando `yt-dlp`, `ffmpeg` y `QuickJS` 100 % en el celular sin servidor externo.

## Características

- **Captura rápida de links:** auto-detección del portapapeles al enfocar la app (solo YouTube/TikTok) y diálogo flotante desde el menú **Compartir** sin salir de YouTube o TikTok.
- **Tarjeta híbrida rápida:** botones `MP4` y `MP3` activos al instante mientras la miniatura, el título y las resoluciones cargan en segundo plano, con selector de calidad opcional.
- **Video MP4:** máxima resolución real hasta 4K sin recodificar video (VP9/AV1 + audio AAC remuxeado a `.mp4`). Toggle en Ajustes para **Modo compatible (H.264 máx. 1080p)**.
- **TikTok sin marca de agua:** interruptor en Ajustes y acceso rápido inline en la tarjeta (activado por defecto). Excluye streams `download`/`watermarked` priorizando `play_addr` limpio con fallback seguro.
- **Carruseles `/photo/` de TikTok:** MP3 intenta extraer el audio; MP4 muestra aviso claro.
- **Audio MP3:** `320 kbps` por defecto con metadatos ID3 y carátula incrustada (fallback automático sin carátula si la miniatura falla). También soporta `MP3 VBR V0` y audio original sin recodificar (`M4A`/`Opus`).
- **Playlists de YouTube:** detecta `list=` (ignorando mixes infinitos `RD*`), pregunta *Solo este video* vs *Toda la playlist*, muestra selector con checkboxes y guarda en subcarpeta propia omitiendo videos privados o eliminados.
- **Cola en segundo plano:** `ForegroundService` (`dataSync`) con notificación de progreso, velocidad, ETA y cancelar. 1 descarga activa por defecto (configurable 1–3) y toggle **Solo Wi-Fi**.
- **Almacenamiento vía MediaStore:** `Movies/ClipVault` (MP4) y `Music/ClipVault` (MP3), visibles en Galería y reproductor de música sin permiso `MANAGE_EXTERNAL_STORAGE`. Nombres saneados con deduplicación (`Titulo (1).mp4`).
- **Historial (Room):** búsqueda, filtros `Todo / MP4 / MP3`, aviso de duplicados, abrir con app del sistema, compartir y borrar (solo registro o también archivo).
- **Motor actualizable:** `io.github.junkfood02.youtubedl-android:0.18.1` (QuickJS + alineación 16 KB). Auto-check silencioso máx. 1 vez cada 24 h en Wi-Fi, selector de canal `Stable` / `Nightly`, botón manual y botón **Actualizar motor y reintentar** en errores.

## Compilación local (Windows)

```powershell
$env:JAVA_HOME = "D:\Android\jdk-17"
$env:ANDROID_HOME = "D:\Android\sdk"
.\gradlew.bat testDebugUnitTest assembleRelease --no-daemon
```

APK Release firmado generado en:
`app\build\outputs\apk\release\app-release.apk`

## Instalación en Android

- **Por cable USB (con Depuración USB activa):**
  ```powershell
  D:\Android\sdk\platform-tools\adb.exe install -r app\build\outputs\apk\release\app-release.apk
  ```
- **Manual:** copia `app-release.apk` a tu celular y ábrelo (habilita *Instalar apps desconocidas* para tu gestor de archivos).

## Keystore de firma

La firma Release se guarda en `keystore/` (excluida en `.gitignore`). Haz respaldo de `keystore/clipvault-release.jks` y `keystore/keystore.properties` si quieres actualizar la app en el futuro sin desinstalar ni perder tu historial.

## Alcance

Uso personal y enlaces públicos únicamente. No salta DRM, paywalls, cuentas privadas ni CAPTCHAs.
