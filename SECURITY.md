# Seguridad, permisos y verificación — ClipVault

ClipVault es software libre (**GNU GPL-3.0**) sin anuncios, sin telemetría, sin analítica y **sin ofuscación de código** (`-dontobfuscate`).

## ¿Por qué Android muestra un aviso al instalar el APK?

Google Play Store prohíbe aplicaciones que descargan videos de YouTube, por lo que ClipVault se distribuye directamente desde **GitHub Releases**. En Android, cualquier APK instalado fuera de Play Store (hasta completar el registro de desarrollador de Google) muestra un aviso genérico de *"App no reconocida / Instalar apps desconocidas"*.

Para minimizar al máximo falsos positivos de Play Protect y antivirus, ClipVault publica **dos variantes oficiales** firmadas con el mismo certificado:

| Variante | Archivo | `REQUEST_INSTALL_PACKAGES` | Actualizaciones |
|---|---|---|---|
| **`standard` (recomendada)** | `ClipVault-X.Y.Z-arm64.apk` | **No** | Avisa dentro de la app y descarga el APK oficial vía navegador (o con Obtainium) |
| **`selfupdate` (opcional)** | `ClipVault-X.Y.Z-arm64-selfupdate.apk` | Sí | Descarga, valida SHA-256 y abre el instalador dentro de la app |

## Auditoría exacta de permisos (`standard`)

- `INTERNET` — descargar enlaces públicos y actualizar `yt-dlp` desde GitHub oficial.
- `ACCESS_NETWORK_STATE` — respetar la opción **Solo Wi-Fi** y auto-check en Wi-Fi.
- `FOREGROUND_SERVICE` y `FOREGROUND_SERVICE_DATA_SYNC` — evitar que Android corte descargas largas en segundo plano.
- `POST_NOTIFICATIONS` — mostrar progreso, velocidad y botón *Cancelar* (opcional en Android 13+).
- `WRITE_EXTERNAL_STORAGE` (`maxSdkVersion="28"`) — solo en Android 8–9 para guardar en `Movies/`, `Music/` y `Pictures/` (en Android 10+ usa `MediaStore` sin permiso de almacenamiento).

**Permisos que ClipVault NUNCA solicita:**
- Sin SMS, llamadas, contactos, ubicación, cámara ni micrófono.
- Sin `BIND_ACCESSIBILITY_SERVICE`, `MANAGE_EXTERNAL_STORAGE`, `WAKE_LOCK` ni SDKs de publicidad/tracking.
- `android:allowBackup="false"`, `cleartextTrafficPermitted="false"` (`network_security_config.xml`) y `dependenciesInfo.includeInApk = false`.
- Si el usuario importa un `cookies.txt` opcional para Instagram, se guarda únicamente en `noBackupFilesDir` (memoria privada de la app, excluida de copias en la nube).

## Certificado oficial de firma

Todos los APKs oficiales de `com.clipvault.app` en GitHub Releases están firmados con la misma clave (esquemas APK v2 y v3):

- **Package ID:** `com.clipvault.app`
- **SHA-256 (sin dos puntos):** `53edd2e24f278882c766d07059ff91d423202fd18524f9ece5dc52caccd9ebb0`
- **SHA-256:** `53:ED:D2:E2:4F:27:88:82:C7:66:D0:70:59:FF:91:D4:23:20:2F:D1:85:24:F9:EC:E5:DC:52:CA:CC:D9:EB:B0`
- **SHA-1:** `00:83:D1:74:B5:E6:DB:68:5D:36:56:07:6C:8D:BD:73:47:6C:32:0F`

### Cómo verificar un APK antes de instalarlo

```bash
# 1. Verificar hash SHA-256 contra CHECKSUMS.sha256 del Release
sha256sum -c CHECKSUMS.sha256

# 2. Verificar firma criptográfica con apksigner
apksigner verify --print-certs ClipVault-1.3.1-arm64.apk
```

También puedes subir el APK (o pegar su SHA-256) en https://www.virustotal.com antes de instalarlo.

## Reporte de vulnerabilidades

Si encuentras un problema de seguridad, abre un *Security Advisory* privado o un issue en https://github.com/saolos12/ClipVault.
