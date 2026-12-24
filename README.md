# mapafest-wear

App Wear OS (Kotlin + Compose para Wear) de MapaFest: lista de próximos
eventos, Tile con el próximo evento, vinculación por código de 6
dígitos y avisos de eventos favoritos (48 h y 24 h antes) y petición de
calificación un día después. Standalone: no necesita app de teléfono ni
Firebase. Backend: Node/Express + PostgreSQL en
https://mapafest-backend.onrender.com (Render gratis, tarda ~1 min en
primera petición).

## Requisitos

- Android Studio (versión reciente) con Wear OS SDK.
- Un emulador Wear OS (API 30+) o un reloj físico con depuración USB.

## Compilar e instalar

```bash
./gradlew.bat assembleDebug        # Windows
./gradlew assembleDebug            # Linux/macOS
```

Genera `app/build/outputs/apk/debug/app-debug.apk`. Para instalar:

- **Emulador:** arrastra el APK a la ventana del emulador, o
  `adb install app/build/outputs/apk/debug/app-debug.apk` con el
  emulador corriendo.
- **Reloj físico:** activa "Depuración USB" en el reloj, conéctalo y
  corre el mismo `adb install`.

## Probar

1. Abre la app: pide permiso de notificaciones (Android 13+) y lista
   los próximos eventos.
2. Cuenta → escribe el código de 6 dígitos de tu Perfil en la web →
   Vincular.
3. "Probar aviso" en Cuenta manda una notificación de prueba.
4. Los avisos reales corren con WorkManager (cada 6 h + al abrir/volver
   a la app y tras vincular); para la demo usa el botón de prueba.
5. Pruebas unitarias: `./gradlew.bat testDebugUnitTest`.

Más detalle en `PROGRESO.md` (estado por tarea) y `EVIDENCIAS.md`
(diagrama de flujo y casos de prueba).
