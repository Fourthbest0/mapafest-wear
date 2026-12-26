# Progreso — MapaFest Wear

Rama de trabajo: `movil` (app de teléfono). El reloj quedó en `main`.
Backend: https://github.com/Fourthbest0/mapafest-backend (publicado en
https://mapafest-backend.onrender.com — tarda en despertar, ~1 min).

## Módulo :mobile (rama movil)

App Android de teléfono (Kotlin + Compose Material3) en `mobile/`,
mismo `applicationId` (mx.mapafest.wear) que el reloj para que Android
las trate como la misma app y Data Layer las empareje. Sin mapa.
Firma: ambas usan la firma debug por defecto en
compilaciones de desarrollo (mismo keystore de depuración de la
máquina); para release hay que configurar el mismo keystore en las
dos.

### Parte 1 — Lista y detalle de eventos (hecho)
- `GET /api/eventos` (público), filtra aprobados futuros y ordena.
- Tarjetas con colores de la web (#14121F fondo, #F5F1E8 texto,
  #FF3D7F de paga, #23D9D9 gratis, #FFB238 acentos); tap → detalle con
  fecha, descripción, link de compra (abre navegador) y ubicación.
- Sin internet: últimos eventos guardados en SharedPreferences como
  JSON crudo + aviso ámbar "Sin conexión · mostrando eventos guardados".
- Campos null del backend se leen con isNull/opt (mismo bug de
  fecha_fin corregido en el reloj, evitado aquí desde el inicio).

### Parte 2 — Login y favoritos (hecho)
- `Sesion.kt`: POST /api/auth/login {email,password} → guarda
  {token, nombre} en SharedPreferences. Credenciales malas → mensaje
  del backend; sin conexión → "Sin conexión".
- Sesión vencida: cualquier 401 de la API lanza TokenExpiradoException
  → se borra la sesión guardada y vuelve la pantalla de login con
  "Tu sesión expiró. Inicia sesión de nuevo." (el JWT dura ~1 h).
- `FavoritosApi.kt`: GET /api/favoritos (ids), POST /api/favoritos,
  DELETE /api/favoritos/:id. 409/404 se tratan como éxito.
- UI: pantalla de login (correo + contraseña), header con "Hola,
  <nombre>" + Salir, corazón ♥/♡ en cada tarjeta y botón en el detalle,
  filtro "Favoritos/Todos" para ver solo los marcados. Sin internet los
  favoritos quedan vacíos y el corazón no cambia (falla en silencio).

### Parte 3 — Reportar evento en Firestore (hecho)
- Botón "Reportar evento" en el detalle: motivo (obligatorio, máx 100)
  + comentario (opcional, máx 500) → `FirebaseFirestore.collection(
  "reportes").add()` con evento_id, evento_nombre, motivo, comentario
  y `creado_en` = serverTimestamp.
- Dependencias: firebase-bom 33.7.0 + firebase-firestore +
  kotlinx-coroutines-play-services (para `.await()`). Plugin
  google-services 4.4.2 en la raíz y aplicado en :mobile SOLO si existe
  `mobile/google-services.json` → el proyecto compila sin el archivo.
- `mobile/google-services.json` está en .gitignore (nunca se sube).
- Sin el json, `reportarEvento` lanza IOException("Firebase no está
  configurado") y la UI muestra "No se pudo enviar el reporte".
- Reglas de Firestore propuestas (pegar en Consola → Firestore →
  Rules → Publish, o `firebase deploy --only firestore:rules`):

```
rules_version = '2';
service cloud.firestore {
  match /databases/{database}/documents {
    match /reportes/{id} {
      allow create: if request.resource.data.keys().hasOnly(
          ['evento_id','evento_nombre','motivo','comentario','creado_en'])
        && request.resource.data.evento_id is int
        && request.resource.data.motivo is string
        && request.resource.data.motivo.size() > 0
        && request.resource.data.motivo.size() <= 100
        && request.resource.data.comentario is string
        && request.resource.data.comentario.size() <= 500;
      allow read, update, delete: if false;
    }
  }
}
```

### Mi cuenta + vinculación del reloj por Data Layer (hecho)
- Barra inferior `NavigationBar` con "Eventos" y "Mi cuenta" (el botón
  "Salir" de la lista se quitó; el cierre de sesión vive en Mi cuenta).
- `PantallaCuenta.kt`: nombre, "Sesión iniciada", "Vincular mi reloj",
  "Desvincular reloj" y "Cerrar sesión".
- `DataLayer.kt`: `enviarCodigoVinculacion()` manda DataMap {codigo}
  por `DataClient.putDataItem` a la ruta "/vincular" (el JWT nunca
  viaja al reloj); `desvincularReloj()` manda "/desvincular".
  `hayRelojConectado()` usa `NodeClient.connectedNodes` solo para el
  mensaje ("se aplicará al reconectar"). Los DataItems se sincronizan
  solos al reconectar.
- Vinculación por código (sin endpoints nuevos): "Vincular mi reloj"
  hace `generarCodigoReloj()` → `POST /api/auth/reloj/codigo` con el
  JWT del usuario (devuelve código de 6 dígitos, válido ~5 min, uno
  solo activo por usuario) y manda el código por Data Layer. El reloj
  lo canjea con su `canjearCodigo()` de siempre → token `tipo:"reloj"`
  de 30 días. Si el reloj no estaba conectado y el código venció, el
  canje falla y hay que tocar "Vincular" otra vez (genera código nuevo).
- Reloj: `SesionWearableService` (WearableListenerService, manifest con
  DATA_CHANGED) recibe "/vincular" → canjea en corrutina IO (el
  HttpURLConnection es bloqueante; `goAsync` no existe en la librería
  v19) → éxito: `guardarVinculacion` + limpia sesión expirada +
  `programarAvisos` + `revisarAvisosAhora`, Toast "Reloj vinculado";
  código rechazado/vencido o sin red → Toast pidiendo reintentar.
  "/desvincular" → `desvincular()` + `cancelarAvisos()` (nuevo en
  Avisos.kt). El código manual de 6 dígitos sigue funcionando igual.
- Dependencias nuevas en ambos módulos: play-services-wearable:19.0.0
  (+ kotlinx-coroutines-android en :app).
- Tokens y códigos nunca se escriben en logs.
- Fix entrega: el intent-filter de DATA_CHANGED necesitaba `<data
  scheme="wear" host="*" pathPrefix="/">`; sin él Play Services no
  entregaba el DataItem a la app ("Failed to deliver message").
- Fix /desvincular: un DataItem sin cambios no genera onDataChanged.
  Ambas rutas ahora llevan "ts" (millis del cel) + setUrgent(); el
  reloj guarda el mayor ts aplicado en prefs aparte (datacapa_orden,
  no la borra desvincular) e ignora órdenes viejas al reconectar.
- PantallaCuenta del reloj se refresca sola ante cambios de
  vinculación (CambiosVinculacion, StateFlow) aunque esté abierta.

### "Ver en el reloj" (hecho)
- Cel: botón "Ver en el reloj" en el detalle → `enviarVerEnReloj()`
  manda `/ver_evento` con id + nombre/fecha/categoría (datos de
  exhibición, por si el evento no está en el top 5 de /reloj o no hay
  internet) + ts + setUrgent(). Mismo patrón que vincular/desvincular.
- Reloj: `SesionWearableService` recibe `/ver_evento` → descarta si el
  ts tiene más de 10 min (orden vieja al reconectar) → guarda en prefs
  `evento_pendiente` (VerEnReloj.kt). Si `AppAbierta` (onResume/onPause
  de MainActivity) navega al detalle vía `EventoParaVer.version`
  (StateFlow); si no, notificación del canal `ver_en_reloj` que abre
  el detalle con extra `abrir_evento`.
- `PantallaDetalleEvento`: muestra lo enviado; si faltan datos busca en
  /api/eventos/reloj y luego en el cache. No encontrado → mensaje +
  Reintentar. Permiso de notificaciones denegado → solo Logcat, no
  truena.
- El filtro `pathPrefix="/"` del manifest ya cubre `/ver_evento`.
- Canal `ver_en_reloj` agregado al chequeo de canales apagados.

### Falta (mobile)
- Poner `mobile/google-services.json` (app Android en Firebase Console)
  y publicar las reglas de arriba.
- Parte 4: Data Layer en los dos sentidos ("Ver en el reloj" y
  "Comentar en el cel" tras calificar).
- Parte 5: mapa (esperar indicación del cliente).

## Hecho (rama avisos → ya mergeada en main)

### Dos avisos por favorito (48 h y 24 h)
- `debeAvisar` → `etapaAviso()`: devuelve 48 (faltan 24–48 h), 24
  (faltan <24 h) o null. Cada etapa notifica una vez por evento.
- Si el primer avistamiento ya es <24 h, solo sale el aviso de etapa
  24 (un solo aviso).
- Deduplicación por clave `"id|fechaMillis|etapa"` en prefs; si cambia
  `fecha_inicio` del evento, las claves viejas se limpian y el evento
  cuenta como nuevo (vuelve a avisar en ambas etapas).
- Texto de la notificación: nombre + "Empieza <fecha> (faltan ~X h)".
- Pruebas migradas a etapaAviso con límites exactos; 11/11 en verde.
- Ojo: la deduplicación vieja (ids sueltos) se ignora; un evento ya
  avisado puede repetir una vez tras actualizar la app.

### Logging de diagnóstico en el worker
- `Log.d` con tag `Avisos` en `AvisosFavoritosWorker`: avisa si salió
  por falta de token o por notificaciones/canal apagados (con cuántos
  favoritos llegaron), cuántos favoritos recibió, y por cada uno su
  nombre, horas que faltan y si se avisó, ya estaba avisado o quedó
  fuera de la ventana. Sin imprimir el token.
- Sirve para depurar en Logcat por qué un aviso no llega aunque el
  worker devuelva SUCCESS.

### Bug: Worker FAILURE por fecha_fin null
- Causa: `json.optString("fecha_fin")` sobre un null de JSON devuelve
  el texto "null" y `Instant.parse("null")` lanzaba excepción →
  `Result.failure()` en Logcat.
- Fix: `parsearFavoritos()` usa `json.isNull("fecha_fin")` y devuelve
  null real. Revisé el resto de campos que lee la app: son NOT NULL en
  el backend, sin riesgo equivalente.
- El worker ahora registra la excepción con `Log.e/Log.w` en vez de
  tragarla.
- Pruebas nuevas de parseo (favorito sin/con fecha_fin); se agregó
  `org.json:json` solo como dependencia de test para que JVM parsee
  JSON de verdad. 10/10 en verde.

### Recarga automática cada 30 s + Tile al día
- `PantallaEventos` recarga la lista cada 30 s mientras la app está en
  primer plano (`recordarPrimerPlano()` con ON_RESUME/ON_PAUSE); al irse
  a segundo plano se cancela y al volver arranca de nuevo. Sin
  parpadeo: la pantalla solo muestra "Cargando" la primera vez; las
  recargas actualizan la lista en caliente.
- Cuando la lista fresca cambia (firma id+fecha), se pide
  `TileService.requestUpdate` para que el Tile se repinte sin esperar
  su ciclo de 15 min.

### No gastar avisos si no se pueden mostrar
- Si el permiso o el canal están apagados cuando corre el worker, no se
  marcan los ids como avisos: al reactivar notificaciones el evento se
  notifica en el siguiente ciclo en vez de perderse.

### Aviso más amplio + texto correcto
- `debeAvisar` ahora cubre "aún no empieza y faltan <48 h" (antes
  exigía 24–48 h). Comparación por instante, no por horas truncadas,
  para no avisar eventos que empezaron hace minutos.
- La notificación muestra el nombre y "Empieza <fecha completa>", así
  ya no dice "Mañana" cuando el evento es hoy. Regla de calificar
  intacta (24–48 h después de terminar).
- Pruebas actualizadas: 8/8 en verde (`testDebugUnitTest`).

### Revisión de favoritos inmediata
- `revisarAvisosAhora()`: encola el mismo `AvisosFavoritosWorker` como
  trabajo único con red (`OneTimeWorkRequest`, KEEP para no duplicar).
- Se dispara al abrir la app (onCreate), al volver del segundo plano
  (ON_RESUME en PantallaEventos) y justo después de vincular la cuenta.
- No repite avisos: los ids ya notificados siguen en SharedPreferences.
- El ciclo periódico de 6 h se mantiene como respaldo.

### Arreglo — canal de notificaciones apagado
- `canalNotificacionesApagado()` en Avisos.kt detecta si la app puede
  notificar pero un canal nuestro ("Avisos de eventos" o "Calificar
  eventos") está en IMPORTANCE_NONE en los ajustes del sistema.
- Cuenta ahora muestra "Avisos desactivados" también en ese caso, y
  "Activar avisos" abre los ajustes de ese canal
  (ACTION_CHANNEL_NOTIFICATION_SETTINGS), con fallbacks a ajustes de
  notificaciones de la app y a la ficha general.
- Ajuste en emulador: cuando no se puede mostrar el diálogo de permiso,
  "Activar avisos" abre directo la ficha de la app
  (ACTION_APPLICATION_DETAILS_SETTINGS), porque
  ACTION_APP_NOTIFICATION_SETTINGS caía en el menú general
  "Apps & notifications". Debajo del botón hay texto guía:
  "Entra a Notifications y activa todo".

### Web — sesión expirada (repo mapafest-frontend)
- Rama `fix/sesion-expirada-jwt`: AuthContext.jsx revisa el `exp` del
  JWT al restaurar localStorage y borra la sesión si ya venció, en vez
  de mantenerla hasta el primer 401. `npm run build` OK.

### Arreglos (feedback)
- "Activar avisos": si el permiso ya se negó de forma permanente o las
  notificaciones se apagaron en Ajustes, el botón abre los ajustes de
  notificaciones de la app (`ACTION_APP_NOTIFICATION_SETTINGS`, con
  fallback a la ficha de la app). Solo vuelve a mostrar el diálogo del
  sistema si aún se puede (`shouldShowRequestPermissionRationale`).
  Además el estado ahora usa `areNotificationsEnabled()`, que también
  detecta avisos apagados en ajustes aunque el permiso exista.
- Recarga al volver (ON_RESUME): nuevo helper `RecargarAlVolver()` con
  `LifecycleEventObserver`. `PantallaEventos` recarga la lista al volver
  a la app (mismo camino que Reintentar, con cache si no hay red) y
  `PantallaCuenta` refresca el estado de avisos sin re-entrar.

### Tarea 6 — EVIDENCIAS.md
- Diagrama del flujo reloj↔backend, tabla de permisos y datos
  guardados, y 15 casos de caja negra (CB-01 a CB-15) con la columna
  "Resultado obtenido" vacía para llenar a mano.

### Tarea 5 — Consistencia visual con la web
- `Colores.kt`: paleta de la web — fondo #14121F, texto #F5F1E8,
  magenta #FF3D7F (de paga), cian #23D9D9 (gratis), ámbar #FFB238.
- `MainActivity`: Box con fondo #14121F detrás de todas las pantallas;
  textos secundarios en #F5F1E8 con alpha, avisos en ámbar.
- `COLOR_PAGADO`/`COLOR_GRATUITO` actualizados (también pintan el Tile).
- `PantallaCuenta` y `PantallaResena`: textos y estrellas con la paleta.

### Tarea 4 — Pruebas unitarias
- `app/src/test/.../AvisosTest.kt`: 8 casos JUnit para `debeAvisar` y
  `debePedirResena` — caso válido (36 h), límites exactos (24 h entra,
  48 h no) e inválidos (muy pronto, ya pasó, no ha terminado).
- `./gradlew.bat testDebugUnitTest` → 8/8 en verde.

### Tarea 3 — Calificar
- `debePedirResena(termino, ahora)` en `Avisos.kt`: pide calificación
  cuando el evento terminó hace 24–48 h (usa `fecha_fin`, si no
  `fecha_inicio`). Misma ventana que `debeAvisar` para que el worker
  de 6 h siempre la atrape.
- El worker también consulta `GET /api/resenas/mias` y no pide
  calificar eventos que ya tienen reseña; ids avisados se guardan en
  prefs (`resenas`) para no repetir.
- `avisarCalificar()`: canal `calificar_eventos`, notificación "¿Qué
  tal estuvo X?" que abre `MainActivity` con extras del evento.
- `PantallaResena` (Resenas.kt): 5 chips de estrellas, POST
  `/api/resenas` con solo `calificacion` (sin comentario, para no
  pisar comentarios de la web). Errores de red/401 manejados.
- Backend: rama `fix/resenas-solo-despues` en mapafest-backend —
  POST /api/resenas rechaza eventos que no han terminado (400) o no
  existen (404), y al actualizar conserva el comentario si no viene
  en el body. **Falta mergear y redesplegar Render.**

### Tarea 2 — Permisos y desconexiones
- Sin internet: `PantallaEventos` guarda la última lista buena en
  SharedPreferences (`cache_eventos`); si la descarga falla muestra los
  eventos guardados con el aviso "Sin conexión · mostrando eventos
  guardados". Solo si nunca hubo datos muestra "Sin conexión".
- Token expirado: si `/api/favoritos` responde 401 el worker llama
  `marcarSesionExpirada()` → desvincula y deja marca; PantallaCuenta
  muestra "Tu sesión anterior expiró" y pide código otra vez.
- Notificaciones negadas: `enviarAvisoPrueba`/`avisar` ya no truena sin
  permiso; PantallaCuenta muestra "Avisos desactivados" con botón
  "Activar avisos" para reintentar el permiso en ejecución.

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
- Mergear `fix/resenas-solo-despues` del backend y redesplegar

## Cómo probarlo
1. `./gradlew.bat assembleDebug` e instalar en el reloj/emulador Wear.
2. Abrir la app → aceptar el permiso de notificaciones.
3. Vincular cuenta (código de 6 dígitos desde la web).
4. Marcar un evento como favorito en la web que sea "mañana" (o dentro de
   24–48 h). El aviso llega cuando el worker corre (cada 6 h); para la
   demo usa el botón "Probar aviso" en Cuenta.
5. Verificar que tocar la notificación abre la app y que no se repite.
6. Sin internet (modo avión): la lista muestra los últimos eventos
   guardados con aviso ámbar.
7. Si el token vence (o se borra del servidor), el próximo ciclo del
   worker desvincula y Cuenta pide código de nuevo.
