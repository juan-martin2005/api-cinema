# Handoff: auditoría y correcciones de api-cinema (2026-12-05)

## Resumen
- Se auditó el proyecto completo y se corrigió en 4 olas. Los cambios los implementaron workers de Orca (Antigravity, modelo Orchestrator Neon); Claude revisó cada diff antes de integrarlo.
- Hay 50 commits en `main` desde `e11254e`, el estado anterior a la auditoría.
- Publicado en `origin/main` el 2026-12-07, con autorización del usuario.
- Respaldo del estado previo: `refs/backup/pre-T0`.
- Los commits siguen Conventional Commits. La skill está en `~/.claude/skills/conventional-commit` y `~/.gemini/skills/conventional-commit`.
- Para ver toda la historia: `git log --oneline e11254e..HEAD`.

## Estado de las pruebas
- Resultado de `./mvnw -B verify` en el `main` final (tras la ola 5): **BUILD SUCCESS**. Hay 115 pruebas: en Windows sin Docker pasan 85 y se omiten las 30 de PostgreSQL.
- En Windows sin Docker, esas 30 pruebas (`PostgresBookingTests`, con Testcontainers) se omiten.
- El 2026-12-07 se ejecutó la suite completa en WSL Ubuntu con Docker: **115 pruebas, 0 fallos, 0 omitidas, BUILD SUCCESS**. Incluye las migraciones V1002, V1003 y V1004 aplicadas en un PostgreSQL real.
- Cómo se ejecutó:
  - como root de WSL, porque el usuario `martin` no está en el grupo `docker`;
  - con Maven dentro de `maven:3.9-eclipse-temurin-21`, con `--network host` y el socket de Docker montado.
- La CI falla si esa suite se omite (commit `e1cdc18`).

## Qué se corrigió
| Ola | Hallazgo | Commits |
|---|---|---|
| 0 | Limpieza previa partida en commits atómicos: código muerto, Clock inyectado, rutas públicas, purgas, borrados con guardas, etc. | `c936152` … `6a01fa3` |
| 1 | N1: cancelar una reserva legacy pagada sin intento de pago devuelve 409 y exige reembolso manual | `7c97dfb` |
| 1 | N11: `markAsUsed` bloquea la fila y hace un update condicional, así que ya no pisa cancelaciones | `7b4a831` |
| 1 | N2: `UserService` bloquea la fila y hace updates dirigidos, así que ya no se reactivan cuentas por una carrera | `1ebaf98` |
| 1 | N5/A13/A09: límites `@Size` de la base de datos, respuestas 415 y ConstraintViolation, prueba de asiento null | `4b95506` `ac3b2d1` `22ef454` |
| 2 | A03/N3: el reconciliador procesa por turnos, con backoff persistente y un tope de 5 regeneraciones de reembolso | `ba3d607` `dec9acc` `17870a4` `2f434c3` |
| 2 | N8: índices de rendimiento y pruebas de PostgreSQL para unicidad e índices | `0e5ef5f` `118df92` `e1cdc18` |
| 3 | N7: un refresh token caducado solo revoca esa sesión | `4c215ac` |
| 3 | N9: `resend-code` responde igual exista o no la cuenta; el OTP se valida por caducidad primero y se compara en tiempo constante | `96818f5` (**BREAKING**) |
| 3 | A16: el OTP se guarda como HMAC-SHA256 y se vacía el cuerpo de los correos de la outbox que agotaron sus reintentos | `5b75ba4` |
| 3 | A12/A17: la documentación OpenAPI coincide con el comportamiento real | `138f3fb` |
| 3 | N10: un fallo de Cloudinary devuelve 502; el máximo de 10 asientos se valida también en el servicio | `5773f45` `c2d2802` |
| 3 | M-02: el JWT se procesa una sola vez por petición | `dd76648` |
| 4 | A07: `GET /api/show-times/paginated` y `GET /api/bookings/my-bookings/paginated`; los endpoints antiguos quedan `@Deprecated` | `0509747` `45ba7af` |
| 4 | A04: compensación en Cloudinary (borra el póster huérfano; el reemplazado se borra después del commit) | `dbca92a` |
| 4 | A02: pagos en arquitectura hexagonal (puerto y adaptador JDBC, scheduler en infraestructura, excepciones de dominio) sin cambio de comportamiento | `4a8d845` `c1d4595` `6743e0e` |
| 5 | `GET /api/formats` exige sesión (decisión del usuario) | `19b6df1` |
| 5 | Vinculación automática en `oauth_identities` cuando el proveedor entrega un correo verificado que ya tiene cuenta: un mismo correo puede entrar por Google y por Facebook. Si la cuenta local no estaba verificada, se borra su contraseña y se revocan sus sesiones (protección contra toma de cuenta previa) | `fec76f4` |
| 5 | N6: las cuentas que solo usan OAuth establecen contraseña con un código enviado por correo (`POST /api/user/me/password/setup-code` y `POST /api/user/me/password`, tabla `password_setup_codes`) | `3b8c61b` `09ab38c` `a509176` |

## Cambios que afectan a clientes o al despliegue
1. `POST /api/email/resend-code` ahora responde siempre **202** con el mismo cuerpo. Antes respondía 200, 400 o 404. Hay que actualizar el frontend.
2. Variable de entorno nueva **`OTP_SECRET`**. Si está vacía, se usa `JWT_SECRET_KEY`. Los OTP emitidos antes del despliegue dejan de valer; caducan en minutos de todos modos.
3. Migraciones nuevas: V1002 (columnas de backoff en `bookings`), V1003 (índices) y V1004 (`password_setup_codes`). V1 y V1001 no se tocaron.
4. Propiedad nueva `app.max-refund-generations` (por defecto 5). Una reserva que llega al tope queda en REFUND_PENDING con un log de error y requiere revisión manual.
5. Los endpoints sin paginar de funciones y de "mis reservas" siguen funcionando, pero quedan marcados como obsoletos.
6. `GET /api/formats` sin sesión responde **401**. Los cines siguen siendo públicos e incluyen sus formatos.
7. El login con Google o Facebook ya no exige `/api/auth/oauth/link` cuando el correo coincide: la vinculación es automática. `/api/auth/oauth/link` queda obsoleto.
8. Endpoints nuevos con sesión iniciada: `POST /api/user/me/password/setup-code` (202, 409 si ya hay contraseña, 429) y `POST /api/user/me/password` (204, 400, 409). Al fijar la contraseña se revocan las sesiones, así que el cliente debe volver a iniciar sesión.

## Decisiones pendientes
Ninguna. Las decisiones sobre `/api/formats` y sobre la contraseña de las cuentas OAuth se resolvieron en la ola 5.

## Pendiente técnico (no se hizo)
- `GlobalExceptionHandler` convierte cualquier `IllegalArgumentException` en 400. Solo depende de ello `BookingController.java:62` (límites de page/size). Conviene migrar ese caso a validación y después quitar el mapeo global.
- `StripeGateway` (infraestructura) sigue usando `ResponseStatusException`. No llega a la capa de aplicación; es opcional.
- Quedan dependencias cruzadas infraestructura→web entre módulos y `ResponseStatusException` en servicios fuera de pagos (por ejemplo `MovieService` para el 409 de duración).
- No hay detección de reutilización de refresh tokens (familias de tokens); haría falta guardar historial.
- Faltan algunas cosas:
  - etiquetas de asiento legacy con CONCAT;
  - medición real de N+1 con datos de volumen;
  - pruebas de perfiles y un snapshot de OpenAPI.
- Restos en el repositorio:
  - Las ramas `juan-martin2005/w1-*` … `w4-*` ya están integradas y se pueden borrar con `git branch -d`, igual que los worktrees en `C:/Users/marti/orca/workspaces/sistema/`.

## Verificación recomendada al retomar
```
wsl -d Ubuntu -u root -- docker run --rm --network host \
  -v /var/run/docker.sock:/var/run/docker.sock -v <clon>:/w -v sistema-m2:/root/.m2 -w /w \
  maven:3.9-eclipse-temurin-21 ./mvnw -B verify   # las 30 pruebas de PostgreSQL deben ejecutarse, no omitirse
git log --oneline e11254e..HEAD
```

## Restricción de cuentas (vigente)
Solo se escribe en plataformas externas con `martin.gonzaless2005@gmail.com` (GitHub `juan-martin2005`). Los conectores vinculados a la otra cuenta están bloqueados en `permissions.deny` de `~/.claude/settings.json`.
