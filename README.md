# ClipVault

[![License: GPL v3](https://img.shields.io/badge/License-GPLv3-blue.svg)](LICENSE)

Aplicación Android nativa (Kotlin + Jetpack Compose + Material 3) 100 % on-device para descargar videos **MP4**, audios **MP3** y **portadas/fotos HD** desde enlaces públicos, ejecutando `yt-dlp`, `ffmpeg` y `QuickJS` dentro del propio celular sin servidor externo.

## Plataformas soportadas (12)
- **Principales (auto-detección de portapapeles):** YouTube, YouTube Shorts, YouTube Music, playlists públicas de YouTube y TikTok (**sin marca de agua** por defecto).
- **Adicionales (pegar manual, Compartir y mosaico rápido; auto-portapapeles opcional en Ajustes):** Instagram, X / Twitter, Facebook, SoundCloud (solo audio), Twitch (clips y VODs), **Reddit** (videos, imágenes y galerías), **Pinterest** (videos y pines HD), **Vimeo**, **Dailymotion** y **Bandcamp** (solo audio).

## Características
- **Captura rápida de links:**
  - Auto-detección del portapapeles al enfocar la app.
  - Diálogo flotante transparente desde el menú **Compartir** sin salir de la app origen.
  - **Mosaico en Ajustes Rápidos** (barra de notificaciones) para bajar el último link copiado desde cualquier pantalla.
  - **Modo descarga rápida (1 toque):** configurable en Ajustes (`Preguntar cada vez`, `Directo en MP4`, `Directo en MP3`).
- **Tarjeta híbrida rápida:** botones `MP4` y `MP3` activos al instante mientras miniatura, título y resoluciones cargan en segundo plano, con selector de calidad opcional.
- **Video MP4:** elige automáticamente la **mejor calidad disponible** de cada video (720p, 1080p, 2K, 4K…) sin recodificar (`VP9`/`AV1` + audio `AAC` remuxeado a `.mp4`). Toggle en Ajustes para **Modo compatible (H.264 máx. 1080p)**.
- **TikTok sin marca de agua:** interruptor en Ajustes y chip inline en la tarjeta (activado por defecto). Excluye streams `download`/`watermarked` priorizando `play_addr` limpio con fallback seguro. Carruseles `/photo/` permiten audio MP3 y avisan en MP4.
- **Audio MP3:** `320 kbps` por defecto con metadatos ID3 y **carátula cuadrada 1:1** (recorte centrado para miniaturas 16:9 / 9:16, con doble fallback automático). También soporta `MP3 VBR V0` y audio original sin recodificar (`M4A`/`Opus`).
- **Plantillas de nombre:** `Título`, `Autor - Título` (sin duplicar autor si ya está en el título), `Título - Autor` y `[Plataforma] Título`.
- **Playlists de YouTube:** detecta `list=` (ignora mixes infinitos `RD*`), pregunta *Solo este video* vs *Toda la playlist*, checklist con checkboxes y subcarpeta propia omitiendo videos privados o borrados.
- **Cola en segundo plano:** `ForegroundService` (`dataSync`) con notificación de progreso, velocidad, ETA y cancelar. 1 descarga activa por defecto (configurable 1–3) y toggle **Solo Wi-Fi**.
- **Buscador integrado de YouTube (`ytsearch:`):** pestaña **Buscar** (y acceso rápido desde la barra de texto) con miniaturas, duración, vistas, búsquedas recientes y botones directos `MP4`, `MP3` y `Portada HD`.
- **Portada HD y fotos de carrusel:** guarda miniaturas en máxima resolución (`maxresdefault` en YouTube) e imágenes públicas de posts/carruseles (TikTok `/photo/`, galerías de Reddit, Pinterest y OpenGraph público) en **`Pictures/ClipVault`** (subcarpeta propia para carruseles).
- **Cookies locales opcionales (`cookies.txt`):** importa tu propio archivo Netscape en **Ajustes** (almacenado solo en `noBackupFilesDir`, sin respaldo en la nube) cuando Instagram solicite sesión (`empty media response`).
- **Almacenamiento vía MediaStore:** `Movies/ClipVault` (MP4), `Music/ClipVault` (MP3) y `Pictures/ClipVault` (portadas/fotos), visibles en Galería y reproductor de música sin permiso `MANAGE_EXTERNAL_STORAGE`. Nombres saneados con deduplicación (`Titulo (1).mp4`) y `--no-mtime`.
- **Historial (Room):** búsqueda, filtros `Todo / MP4 / MP3 / Fotos`, aviso de duplicados, abrir con app del sistema, compartir y borrar (solo registro o también archivo).
- **Motor actualizable:** `io.github.junkfood02.youtubedl-android:0.18.1` (QuickJS + alineación 16 KB). Auto-check silencioso máx. 1 vez cada 24 h en Wi-Fi, canal `Stable` / `Nightly`, botón manual y **Actualizar motor y reintentar** en fallos.
- **Auto-actualizador de la app (GitHub Releases):** revisa silenciosamente máx. 1 vez cada 24 h si existe un APK nuevo, descarga por HTTPS con barra de progreso, verifica **SHA-256** automático y abre el instalador nativo de Android (también disponible manualmente en Ajustes).

## Compilación local

Requiere JDK 17 y Android SDK 35 (`local.properties` con `sdk.dir`).

```powershell
# Variante recomendada (sin REQUEST_INSTALL_PACKAGES)
.\gradlew.bat testStandardDebugUnitTest assembleStandardRelease --no-daemon

# Variante opcional con instalador in-app
.\gradlew.bat assembleSelfupdateRelease --no-daemon
```

Para firmar `release`, crea `keystore/keystore.properties` (ignorado por Git):

```properties
storeFile=keystore/clipvault-release.jks
storePassword=...
keyAlias=clipvault
keyPassword=...
```

APKs generados en `app/build/outputs/apk/<flavor>/release/` (`arm64-v8a`, `minSdk 26`, `targetSdk 35`).

## Instalación y confianza
- Descarga **`ClipVault-X.Y.Z-arm64.apk`** (variante `standard`, recomendada, **sin** permiso `REQUEST_INSTALL_PACKAGES`) desde [Releases](https://github.com/saolos12/ClipVault/releases/latest) e instálalo habilitando *Instalar apps desconocidas*.
- Si prefieres actualización con instalador integrado dentro de la app, descarga `ClipVault-X.Y.Z-arm64-selfupdate.apk` (misma firma; puedes cambiar entre ambas sin perder tu historial).
- También compatible con **Obtainium** apuntando directo a `https://github.com/saolos12/ClipVault`.
- **¿Por qué sale un aviso de Android / Play Protect?** Google Play no permite descargadores de YouTube, así que los APKs fuera de la tienda muestran un aviso genérico hasta que Google verifica la firma. Consulta [SECURITY.md](SECURITY.md) para ver la auditoría completa de permisos, CI público, `CHECKSUMS.sha256` y la huella oficial SHA-256 del certificado:
  `53:ED:D2:E2:4F:27:88:82:C7:66:D0:70:59:FF:91:D4:23:20:2F:D1:85:24:F9:EC:E5:DC:52:CA:CC:D9:EB:B0`
- Instalación por USB con ADB:
  ```bash
  adb install -r ClipVault-1.3.1-arm64.apk
  ```
- Para activar el **mosaico rápido**, baja la barra de notificaciones, toca el lápiz de editar mosaicos y arrastra **ClipVault**.

## Licencia y alcance
Distribuido bajo licencia **GNU GPL-3.0** (ver [LICENSE](LICENSE)), en cumplimiento con `youtubedl-android` y `ffmpeg`. Uso únicamente con enlaces públicos autorizados; no salta DRM, paywalls, cuentas privadas ni CAPTCHAs.
