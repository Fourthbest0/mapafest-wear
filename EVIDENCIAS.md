# Evidencias — MapaFest Wear

App Wear OS standalone (sin teléfono, sin Firebase). Backend Node/Express
+ PostgreSQL en https://mapafest-backend.onrender.com (Render gratis:
la primera petición puede tardar ~1 min mientras despierta).

## 1. Diagrama del flujo reloj ↔ backend

```
                        ┌──────────────────────────┐
                        │       Reloj (Wear OS)     │
                        │                          │
                        │  MainActivity (Compose)  │
                        │   ├─ PantallaEventos      │
                        │   ├─ PantallaCuenta       │
                        │   └─ PantallaResena       │
                        │                          │
                        │  ProximoEventoTileService│
                        │  AvisosFavoritosWorker   │
                        │   (WorkManager, 6 h)     │
                        └───────┬──────────┬───────┘
              HTTPS/JSON        │          │
        (público, sin token)    │          │  (Bearer token 30 días)
                                ▼          ▼
              GET /api/eventos/reloj   /api/favoritos
                                        /api/resenas/mias
                                        POST /api/resenas
                                ┌───────┴──────────┐
                                │   Backend        │
                                │  Express + JWT   │
                                │  PostgreSQL      │
                                └──────────────────┘

Vinculación (una vez, desde la web):
  Web genera código de 6 dígitos (5 min, un solo uso)
    → reloj: POST /api/auth/reloj/canjear {codigo}
    → backend devuelve {token, usuario}
    → reloj guarda token en SharedPreferences (30 días)
```

Flujo de avisos:

```
Worker cada 6 h (solo con red)  +  ejecución única al abrir/volver
  │                              a la app y justo después de vincular
  ▼
  → GET /api/favoritos
  → si notificaciones o canal están apagados → no marca nada y sale
  → para cada favorito:
       si aún no empieza y faltan 24–48 h → notificación (etapa 48)
       si aún no empieza y faltan <24 h  → notificación (etapa 24)
         · si el primer avistamiento ya es <24 h → solo etapa 24
         · cada etapa avisa una vez; si cambia fecha_inicio el evento
           cuenta como nuevo
         · la notificación dice "Empieza <fecha> (faltan ~X h)"
       si terminó hace 24–48 h y no hay reseña → notificación "¿Qué tal estuvo X?"
  → claves "id|fecha|etapa" en SharedPreferences (no se repiten)
  → tocar notificación abre la app (lista o pantalla de calificación)
```

Refresco de la pantalla de eventos:

```
App en primer plano → recarga GET /api/eventos/reloj cada 30 s
  (sin volver a "Cargando": actualiza la lista en caliente)
  → si la lista cambió → TileService.requestUpdate repinta el Tile
App en segundo plano → la recarga se pausa; al volver (ON_RESUME)
  recarga una vez y revisa favoritos (trabajo único)
```

## 2. Permisos y datos guardados

### Permisos (AndroidManifest.xml)

| Permiso | Para qué | Cuándo se pide |
|---|---|---|
| `INTERNET` | Llamar al backend | Automático |
| `POST_NOTIFICATIONS` | Mostrar avisos y calificaciones | En ejecución, al abrir la app (Android 13+) |
| `RECEIVE_BOOT_COMPLETED` | Que WorkManager reagende los avisos tras reiniciar el reloj | Automático |

Si el usuario niega `POST_NOTIFICATIONS` la app no truena: en Cuenta se
muestra "Avisos desactivados" con botón "Activar avisos".

### Datos guardados (SharedPreferences, privados de la app)

| Archivo | Contenido | Cuándo |
|---|---|---|
| `cuenta_reloj` | `token` (JWT 30 días), `nombre`, marca `sesion_expirada` | Al vincular con código |
| `cache_eventos` | Últimos eventos de `/api/eventos/reloj` en JSON | Cada carga exitosa |
| `avisos_enviados` | IDs de eventos ya avisados (`ids`) y ya solicitados para calificar (`resenas`) | Cada ciclo del worker |

No se guarda nada fuera de la app; no hay Firebase ni analítica.

## 3. Casos de caja negra

| ID | Pasos | Resultado esperado | Resultado obtenido |
|---|---|---|---|
| CB-01 | Abrir la app con internet | Lista los próximos eventos con fecha y tipo (De paga/Gratis) | |
| CB-02 | Abrir la app en modo avión | Muestra los últimos eventos guardados + aviso "Sin conexión · mostrando eventos guardados" | |
| CB-03 | Abrir la app en modo avión sin datos previos | Mensaje "Sin conexión" con botón Reintentar | |
| CB-04 | Cuenta → escribir código de 6 dígitos válido (de la web) → Vincular | Muestra "Vinculado como <nombre>" | |
| CB-05 | Cuenta → código inválido o expirado | Mensaje de error del backend, sin vincular | |
| CB-06 | Negar el permiso de notificaciones al abrir la app | La app funciona normal; en Cuenta aparece "Avisos desactivados" + botón "Activar avisos" | |
| CB-07 | Cuenta → "Probar aviso" | Llega notificación "Prueba MapaFest" que vibra y al tocarla abre la app | |
| CB-08 | Favorito en la web a <48 h de empezar (hoy o mañana) + worker corre | Notificación con nombre, fecha de inicio y horas restantes | |
| CB-08b | El mismo favorito cruza la marca de 24 h después del primer aviso | Llega un segundo aviso (etapa 24); si se descubre ya a <24 h solo hay uno | |
| CB-08c | Cambia la fecha del evento en la web | El evento cuenta como nuevo: puede avisar de nuevo en ambas etapas | |
| CB-09 | Evento favorito ya avisado en ambas etapas | No se repiten las notificaciones en ciclos siguientes | |
| CB-09b | Notificaciones o canal "Avisos de eventos" apagados cuando corre el worker | No se marca el evento como avisado; al reactivarlos se notifica después | |
| CB-09c | Dejar la app abierta en la lista >30 s | La lista se recarga sola sin parpadeo; si hay eventos nuevos el Tile se actualiza | |
| CB-10 | Evento favorito que terminó hace 24–48 h sin reseña | Notificación "¿Qué tal estuvo X?" → abre pantalla de calificación | |
| CB-11 | Calificar con 1–5 estrellas | POST /api/resenas guarda la calificación; pantalla "¡Gracias por calificar!" | |
| CB-12 | Evento ya calificado en la web | El worker no vuelve a pedir calificación | |
| CB-13 | Token vencido (>30 días) o revocado | Próximo ciclo del worker desvincula; Cuenta pide código y muestra "Tu sesión anterior expiró" | |
| CB-14 | Deslizar a la Tile | Muestra el próximo evento con su color por categoría | |
| CB-15 | Sin favoritos | El worker no manda notificaciones y la app funciona igual | |
