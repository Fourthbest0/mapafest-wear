# Progreso — MapaFest Wear

Rama de trabajo: `avisos` (no mezclar con `main`).
Backend: https://github.com/Fourthbest0/mapafest-backend (publicado en
https://mapafest-backend.onrender.com — tarda en despertar, ~1 min).

## Hecho

### Tarea 1 — Aviso de favoritos
- `Avisos.kt`: lógica pura `debeAvisar(fechaInicio, ahora)` — avisa cuando
  falta entre 24 y 48 h para el evento ("un día antes" con margen).
- `AvisosFavoritosWorker` (WorkManager, cada 6 h, solo con red): llama
  `GET /api/favoritos` con `Authorization: Bearer <token>`, filtra con
  `debeAvisar` y manda notificación local. IDs ya avisados se guardan en
  SharedPreferences (`avisos_enviados`) para no repetir.
- Canal `avisos_eventos` con vibración; tocar la notificación abre
  `MainActivity`. Si falta el permiso `POST_NOTIFICATIONS` no truena:
  solo no se muestra.
- `programarAvisos()` se llama en `MainActivity.onCreate`; el permiso se
  pide en ejecución en Android 13+. `RECEIVE_BOOT_COMPLETED` para que
  WorkManager reagende tras reinicio.
- Botón "Probar aviso" en PantallaCuenta (visible siempre) para la demo.
- Dependencias nuevas: `androidx.work:work-runtime-ktx:2.9.1`,
  `junit` (para la tarea 4).
- `tokenVinculado()` en `CuentaReloj.kt` expone el token guardado.

## Falta
- Tarea 2: permisos y desconexiones (mensaje si niegan notificaciones,
  eventos cacheados sin internet, 401 → volver a vincular).
- Tarea 3: calificar evento (POST /api/resenas, 1–5 estrellas, un día
  después). Ojo: el backend hoy acepta reseñas de eventos que no han
  pasado — hay que corregirlo en el repo del backend (rama aparte).
- Tarea 4: pruebas unitarias de `debeAvisar`.
- Tarea 5: consistencia visual (fondos/colores de la web).
- Tarea 6: `EVIDENCIAS.md`.

## Cómo probarlo
1. `./gradlew.bat assembleDebug` e instalar en el reloj/emulador Wear.
2. Abrir la app → aceptar el permiso de notificaciones.
3. Vincular cuenta (código de 6 dígitos desde la web).
4. Marcar un evento como favorito en la web que sea "mañana" (o dentro de
   24–48 h). El aviso llega cuando el worker corre (cada 6 h); para la
   demo usa el botón "Probar aviso" en Cuenta.
5. Verificar que tocar la notificación abre la app y que no se repite.
