# Revisión técnica de planes

## 1. Criterios

Leer contenido completo recibido por Orca, contrastar archivos y pruebas y distinguir recomendación de fallo. No aprobar planes truncados. Conservar contratos; migraciones nuevas, sin reescritura del historial; ningún borrado en cascada de reservas para resolver eliminación del catálogo.

## 2. Observaciones comunicadas durante la revisión

- AuthResponseDto importado pero no usado: clasificar como limpieza.
- RedisCacheManager ya usa transactionAware: evitar proponerlo como corrección ausente.
- Refresh token ya usa PESSIMISTIC_WRITE: no declarar carrera por falta de bloqueo.
- La política permitAll del catálogo se complementa con @PreAuthorize en escrituras.
- Resultado Maven comunicado: 23 casos OK y 22 PostgreSQL omitidos.
- Validación null en seats reproducida con Validator y mapper, no por HTTP.
- Posible eliminación de salas: comprobar FK seats y ausencia de cascada; conservar reservas y exigir caso sin funciones.

## 3. Entregas finales

Recibidas y leídas: Antigravity 6/6 partes y OpenCode 9/9 partes. Ambas requirieron revisión. Dictámenes y versiones corregidas a continuación.
## Plan de Trabajo Corregido - Revision Codex

# Plan de Trabajo Corregido - Revision Codex

## 1. Clasificacion de Observaciones

### Aceptados (Alcance Inmediato)
- H1 [Defecto Demostrado - Medio]: CinemaRoomRequestDto.java:19 permite seats=[null], derivando en NullPointerException en SeatMapper.java:42. Aceptado: anadir @NotNull sobre el elemento generico y prueba HTTP con MockMvc esperando 400.
- H6 [Defecto de Validacion - Medio]: ChangeUserPasswordDto.java:7 omite restriccion de longitud. Aceptado: anadir @Size(min = 8, max = 72) en el DTO y validar en UserService.
- H14 [Riesgo de Configuracion - Alto]: application.yaml:62-64 fija spring.profiles.active: [dev]. Aceptado como riesgo preventivo: retirar el perfil activo por defecto para evitar ejecucion inadvertida de catalogo demo y DemoAdminConfig en produccion.
- H9 [Riesgo Concurrencia - Alto (Alcance Corregido)]: Reconciliador con LIMIT 100 puede generar inanicion ante fallos persistentes. Aceptado con la directriz de Codex: nunca marcar pagos ambiguos como FAILED terminal ni liberar asientos por agotar reintentos. Implementar backoff temporal justo (last_attempt_at), mantener el estado pendiente y emitir alertas a observabilidad sin desocupar inventario.
- H2/H3 [Limpieza Menor - Bajo]: Imports no referenciados en AuthenticationService y utilitarios inertes (PaginationUtils, @EnableAsync). Aceptado como limpieza cosmetica sin impacto funcional.

### Descartados (Falsos Positivos / Comportamiento por Diseno)
- H7 [Logout global]: Descartado. Invalidar session_version en users revocaria todas las sesiones concurrentes de un usuario, violando el contrato de sesion individual del logout REST actual.
- H8 [Filtro JWT usuario eliminado]: Descartado. userDetailsService.loadUserByUsername() resuelve y valida la existencia del usuario previamente en AuthConfig, capturando el error en el filtro. La excepcion en sessionVersion() representaria unicamente una carrera hipotetica inter-lectura.

### Diferidos (Requieren Diseno de Arquitectura / Contrato Externo)
- H4 [Hardening OTP]: Diferido. SHA-256 sobre 6 digitos es trivialmente vulnerable a tablas arcoiris y mail_outbox retiene el cuerpo. Requiere diseno integral con secreto HMAC externo, expiracion estricta y purga periodica de outbox; no bloquea la version actual.
- H5 [Contrato API EmailController]: Diferido. Cambiar @RequestParam a @RequestBody altera el contrato de clientes frontend existentes. Se programara para versionado API.
- H10 [Consultas N+1]: Diferido. Evitar fetch join en colecciones paginadas para no forzar paginacion en memoria en Hibernate. Se abordara con benchmarks y @EntityGraph selectivo tras perfilado.
- H12 [Cloudinary Compensacion]: Diferido. No aplicar borrados en finally incondicionales ni en afterCommit. Requiere un patron Outbox/Saga durable para compensaciones transaccionales asincronas.
- H13 [SMTP Outbox fuera de Tx]: Diferido. Extraer mail.send() fuera de la transaccion exige implementar un esquema de leases con expiracion para prevenir envios duplicados en arquitecturas multi-instancia.

---

## 2. Fases de Ejecucion Propuestas

### Fase 1: Defectos Comprobados y Robustecimiento de Validaciones
1. CinemaRoom DTO: En CinemaRoomRequestDto.java, declarar @Valid List<@NotNull @Valid SeatRequestDto> seats.
2. Prueba HTTP: Incorporar caso de prueba en BookingPaymentTests enviando {"cinemaId":"...","name":"Sala","seats":[null]} validando respuesta HTTP 400 Bad Request.
3. Password DTO: Anadir anotacion @Size(min = 8, max = 72) sobre campos de contrasena en ChangeUserPasswordDto.java.
4. Limpieza: Remover imports huerfanos en AuthenticationService.java y ShowTimeEntity.java.

### Fase 2: Configuracion Segura y Resiliencia del Reconciliador
1. Configuracion Base: Remover spring.profiles.active: [dev] de src/main/resources/application.yaml.
2. Reconciliador de Pagos: En PaymentService.java, incorporar backoff justo para reservas en reintento, evitando bloquear la cola ante fallos repetidos sin forzar estados terminales erroneos ni desocupar asientos ambiguos.


## Dictamen Codex sobre Antigravity

Informe original leído completo (6/6); plan original no aprobado por falsos positivos y recomendaciones que cambiaban semántica o liberaban pagos ambiguos. Solicitada revisión en task_4a39b0c820fc, ctx_bd15bb6553e0. Plan corregido leído completo y aceptado como priorización, con precisiones: validar longitud solo en contraseña nueva/confirmación, incluir límite UTF-8 BCrypt, conservar import FormatEntity usado y elegir compensación durable mínima sin exigir Saga. No es autorización de implementación ni especificación completa del diseño de backoff.

## Incidencia de coordinación

Tras reanudación cambió runtime Orca y los handles antiguos dejaron de resolver. Dos mensajes a dispatches terminados fueron rechazados (dispatch_inactive); se crearon tareas específicas de revisión en sesiones actuales verificadas. La liberación de ctx_a0ffc0ba5f26 quedó release_unknown tras inspección y reintento: terminal antiguo no localizable, proceso no verificable. No se cerraron terminales por aproximación. Su tarea sí tiene worker_done aceptado. OpenCode original es terminal externo y Orca lo retiene automáticamente.

## Plan corregido secciones 13-14

PLAN CORREGIDO - secciones 13-14 (solo lectura; sin Maven, sin cambios)

DESCARTADOS
- D-03: falso positivo. plan/config-probe.log: FACEBOOK_DEFAULT_SCOPES=[public_profile, email]; CommonOAuth2Provider.FACEBOOK ya incluye email. No restaurar scope ni probar OAuth.
- D-12: /api/formats es privado por diseño; no hay requisito público. No tocar SecurityConfig; D-08 solo documentará que requiere auth.
- D-13: el rate limit cuenta todos los intentos y el README lo declara; no separar check/recordFailure ni resetear en login exitoso.
- D-16 creatAt, D-17 languages, M-07 rutas no REST y M-13 PEN fijo: se mantienen; no renombrar, poblar, reestructurar ni configurar moneda.
- Validación: SeatRequestDto ya tiene Positive/PositiveOrZero; FormatRequestDto ya tiene DecimalMin>0; capacity=seats.size. No añadir anotaciones redundantes ni validar capacity contra asientos.
- D-20 no requiere tocar SeatRequestDto; solo falta @NotNull en el elemento null de la lista.

ACEPTADOS
P1
- D-01: @Size(min=8,max=72) en los campos de contraseña de ChangeUserPasswordDto y guard en servicio. Confirmado: el validador acepta x (SHORT_CHANGE_PASSWORD_VIOLATIONS=0). Prueba x, 7, 8, 72, 73.
- D-02: quitar el default dev o exigir perfil explícito; prueba de arranque sin perfil y README.

P2 contratos/errores
- D-04: corregir solo la anotación Swagger PATH->QUERY; las rutas HTTP no cambian.
- D-05: documentar y probar confirm/cancel reales (409 no pagada; 200 cancelación idempotente).
- D-06: 401/403 con el mismo ErrorResponse.
- D-07: handlers para HttpMessageNotReadable, MissingServletRequestParameter, ConstraintViolation y MultipartException. Conservar 413 (multipart demasiado grande) y 415 (media type no soportado); no convertirlos a 400. Cuerpo ErrorResponse y mensajes sanitizados.
- D-08: corregir schemas 200 y descripciones de acceso; formatos quedan privados.
- D-09: refresh expirado documentado como 401.

P2 funcional/infra
- D-10: bloquear borrado con 409 si hay asientos/funciones; no cascada destructiva.
- D-11: excepción específica y 409 correcto para función con reservas.
- D-14: paridad test-schema/Flyway o Flyway en H2; no modificar V1001 aplicado; si hace falta esquema, migración nueva.
- D-15: job CI con PostgreSQL/Docker y fallo si Skipped>0.
- D-19: backoff/next_attempt_at con migración nueva (no V1001); prueba de 101 pendientes.
- D-20: List<@NotNull @Valid SeatRequestDto>; NPE del mapper demostrado, 400 HTTP pendiente de verificar. No añadir validaciones redundantes ni tocar capacity.

P3 aceptados (sin bloqueo)
- D-18 documentación Cloudinary; M-02 parseo JWT una vez; M-04 toString sin password; M-08/M-12/M-16 contratos/docs con alcance corregido; M-11/M-17/M-18 limpieza; M-19 diff local.

DIFERIDOS
- M-03/M-05 y cualquier N+1: no medido. No añadir join fetch a colecciones paginadas sin estrategia; medir y, si procede, proyección/DTO o dos consultas/batch.
- M-01 (SQL en capa de aplicación): refactor arquitectónico P3, sin relación con N+1.
- M-10: índices duplicados en V1001; V1001 ya aplicado, no se edita; evaluar migración nueva.
- M-06 limpieza Cloudinary, M-09 hash OTP y M-14 cobertura/estática: diseño/migración posterior.

PRUEBAS (orden)
1. changePasswordRejectsInvalid: x/7/8/72/73 -> 400/400/200/200/400.
2. startupWithoutProfileDoesNotLoadDemoCatalog.
3. verifyEmailOpenApiUsesQueryParams (sin path params; rutas intactas).
4. confirmUnpaidBookingReturns409; cancelAlreadyCancelledReturns200.
5. unauthenticatedAndForbiddenUseErrorResponseSchema.
6. malformedJsonReturns400ErrorResponse; oversizedMultipartKeeps413; unsupportedMediaTypeKeeps415.
7. userAndRoom200SchemasMatchControllers; formatsRequireAuthentication (401 sin token; privado).
8. refreshExpiredReturns401.
9. deleteRoomWithSeatsReturns409.
10. updateShowtimeWithActiveBookingReturnsSpecificConflict.
11. testSchemaMatchesFlyway.
12. postgresSuiteIsNotSkippedInCi.
13. reconcilerProcessesBeyondFirst100.
14. nullSeatElementReturns400 (verificación pendiente; hoy NPE en mapper).
15. openApiMovieDescriptionMentionsCloudinary.
16. jwtFilterParsesTokenOnce; userEntityToStringDoesNotExposePassword.

GUARDRAILS
- Orden: preflight/diff -> P1 -> contratos/errores -> funcional -> infra tests -> P3 -> cierre.
- No tocar V1001; migraciones nuevas.
- No cambiar rutas, PEN, creatAt, languages, formatos privados ni rate limit.
- No unificar 413/415 a 400.
- No optimizar N+1 sin medición ni join fetch paginado.


## Dictamen Codex sobre OpenCode

Informe original leído completo (9/9 partes), rechazado como plan ejecutable por falso positivo Facebook y propuestas que cambiaban producto sin requisito. Revisión task_c31a964a8d92 / ctx_8860eabee379 recibida completa y aceptada como priorización corregida. Precisiones finales: longitud solo nueva/confirmación y límite UTF-8 BCrypt; gate PostgreSQL antes de refactor; probar duplicados PostgreSQL sin forzar migraciones a H2; revisión documental en vez de test literal de palabra Cloudinary. D12 no prueba intención de producto: se conserva acceso privado vigente, sin afirmar que se conozca su motivación.

Ambas tareas de auditoría y ambas tareas de revisión tienen worker_done succeeded aceptado. Sus planes son propuestas para una fase posterior; ninguna corrección funcional se implementó. La estrategia consolidada de Codex prevalece sobre originales y propuestas de agentes.
