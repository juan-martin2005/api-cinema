> Informe original del agente, con observaciones no aceptadas. Prevalecen hallazgos.md y revision-planes.md. No ejecutar este plan original.

## Informe auditoría parte 1/9

[Informe de auditoría — parte 1/9]

# Informe de auditoría — Sistema de reservas de cine

**Proyecto:** `E:\universidad\APP_SPRING_BOOT\sistema`  
**Fecha:** 2026-10-31  
**Base auditada:** `HEAD 42a83c0` + cambios locales sin commit  
**Modalidad:** auditoría de solo lectura, sin ejecutar Maven, sin leer `.env`, sin modificar archivos del proyecto  
**Destinatario:** Codex (coordinador)  
**Estado:** informe final

---

## 1. Resumen ejecutivo

El proyecto tiene un núcleo funcional sólido: reservas con bloqueo pesimista, control de concurrencia, idempotencia de pagos y webhooks, rotación de refresh tokens, revocación de sesiones JWT, OTP con límites, outbox de correo y una suite de pruebas de comportamiento considerable. Los reportes existentes en `target/surefire-reports` muestran **45 pruebas descubiertas, 23 ejecutadas correctamente, 0 fallos, 0 errores y 22 omitidas**; las 22 omitidas son la suite PostgreSQL/Testcontainers, que no corrió localmente por falta de Docker. Codex confirmó además `BUILD SUCCESS` con `mvn verify`, sin `.env`.

Sin embargo, el árbol de trabajo **no está listo para un cierre limpio**:

- Hay **3 defectos de prioridad alta**: cambio de contraseña sin política de longitud, perfil `dev` activo por defecto en el cambio local de `application.yaml`, y eliminación del scope de Facebook en ese mismo cambio.
- Hay **12 defectos de prioridad media** concentrados en contratos Swagger, esquema de errores, validaciones, borrado de salas, endpoint de formatos, rate limiting y paridad del esquema de pruebas.
- Hay **3 defectos menores** de contrato/API (`creatAt`, `languages`, documentación de Cloudinary).
- La cobertura cualitativa es buena en pagos, concurrencia y autenticación, pero **débil en contratos, validación de entrada, errores HTTP, migraciones y calidad de CI**.
- El diff local mezcla cambios cosméticos con **dos cambios funcionales de riesgo**; deben aceptarse o revertirse explícitamente antes de commitear.

**Veredicto:** el diseño central es defendible y las pruebas existentes aportan valor real, pero la entrega requiere resolver los P1, alinear los contratos y cerrar la brecha de pruebas PostgreSQL/CI antes de considerarse lista para producción o para una revisión final sin observaciones.

### Conteo de hallazgos

| Clasificación | P1 | P2 | P3 | Total |
|---|---:|---:|---:|---:|
| Defectos | 3 | 14 | 3 | 20 |
| Mejoras | 0 | 0 | 19 | 19 |

> Prioridades: **P1** = seguridad, pérdida de datos o bloqueo de despliegue; corregir antes de mergear. **P2** = defecto funcional o de contrato con impacto operativo; corregir en la siguiente iteración. **P3** = calidad, documentación, rendimiento o deuda técnica; planificar en backlog.

---

## 2. Alcance, método y limitaciones

### 2.1 Alcance

Se revisó el código fuente completo del proyecto, con énfasis en:

- 230 archivos Java.
- 13 controladores REST.
- 9 interfaces de contrato Swagger/OpenAPI.
- DTOs de entrada y salida.
- Servicios de aplicación, mappers, repositorios y entidades JPA.
- Configuración de seguridad, JWT, OAuth2, CORS, cache y OpenAPI.
- Manejo global de excepciones.
- Migraciones Flyway y catálogo de demostración.
- Esquema de pruebas H2 y suite Testcontainers.
- README, `HELP.md`, `.env.example`, `compose.yaml`, `.gitignore` y workflow de CI.
- Diff local sin commit.

### 2.2 Método

- Lectura estática de archivos con evidencia `archivo:línea`.
- Contraste entre controlador, contrato Swagger, DTO, servicio y configuración.
- Contraste entre migraciones Flyway y `src/test/resources/test-schema.sql`.
- Revisión de reportes Surefire ya existentes en `target/surefire-reports`.
- Revisión de `git diff` y `git status --short`.
- Búsqueda de marcadores `TODO`, `FIXME`, `XXX`, `HACK`.
- Búsqueda de usos reales de utilidades y métodos sospechosos de estar muertos.

### 2.3 Limitaciones

- **No se ejecutó Maven.** Los resultados de pruebas citados provienen de los reportes existentes en `target/surefire-reports`, no de una corrida nueva.
- **No se ejecutó Docker.** La suite `PostgresBookingTests` no se validó localmente; sus 22 pruebas figuran como omitidas.
- **No se leyó `.env`** ni se accedió a secretos reales.
- **No se hizo análisis dinámico** de la aplicación levantada, salvo la evidencia indirecta de los tests MockMvc existentes.
- **No se modificó ningún archivo del proyecto.** Este informe se guarda fuera del repositorio, en `C:\Users\marti\.opencode\plan`.
- El árbol de trabajo contiene además un directorio no rastreado `plan/` en la raíz del proyecto; no se tocó ni se eliminó.

---

## 3. Estado de pruebas

### 3.1 Resultado consolidado

| Clase de prueba | Descubiertas | Ejecutadas | Fallos | Errores | Omitidas | Tiempo | Evidencia |
|---|---:|---:|---:|---:|---:|---:|---|
| `BookingPaymentTests` | 20 | 20 | 0 | 0 | 0 | 11.16 s | `target/surefire-reports/TEST-com.jg.sistema.BookingPaymentTests.xml` |
| `CacheSerializationTests` | 1 | 1 | 0 | 0 | 0 | 0.039 s | `target/surefire-reports/TEST-com.jg.sistema.CacheSerializationTests.xml` |
| `PostgresBookingTests` | 22 | 0 | 0 | 0 | 22 | 0.002 s | `target/surefire-reports/TEST-com.jg.sistema.PostgresBookingTests.xml` |
| `SistemaApplicationTests` | 1 | 1 | 0 | 0 | 0 | 1.093 s | `target/surefire-reports/TEST-com.jg.sistema.SistemaApplicationTests.xml` |
| `StripeSignatureTests` | 1 | 1 | 0 | 0 | 0 | 0.060 s | `target/surefire-reports/TEST-com.jg.sistema.StripeSignatureTests.xml` |
| **Total** | **45** | **23** | **0** | **0** | **22** | — | `target/surefire-reports/*.txt` |

### 3.2 Lectura correcta del resultado

- El build existente terminó en **BUILD SUCCESS**; Codex confirmó 45 descubiertas, 23 ejecutadas OK y 22 PostgreSQL omitidas por Docker no disponible.
- Las 22 pruebas PostgreSQL **no se ejecutaron**; no son 22 pruebas verdes. `PostgresBookingTests` usa `@Testcontainers(disabledWithoutDocker = true)` en `src/test/java/com/jg/sistema/PostgresBookingTests.java:10`.
- La suite H2/MockMvc sí cubre comportamiento relevante: reservas concurrentes, expiración, checkout, webhook idempotente, reembolsos, rotación de refresh token, revocación JWT, OTP y serialización de cache.
- El XML de `BookingPaymentTests` registra un `WARN` de `HttpMessageNotReadableException` por `Unrecognized property "seats"` en `CinemaRoomUpdateDto`. Es evidencia de que el JSON malformado se resuelve con el resolver por defecto, no con un handler propio (ver D-07).

### 3.3 Valor y límites de la suite actual

**Fortalezas:**

- Pruebas de integración con `@SpringBootTest` y `MockMvc`.
- Cobertura de concurrencia y carreras por asientos.
- Verificación de idempotencia de webhooks y reintentos de checkout.
- Verificación de que el precio y la moneda se calculan en servidor.
- Verificación de revocación de sesiones y permisos retirados.
- Prueba de firma Stripe.
- Prueba de serialización de cache.
- Prueba de contexto de aplicación.

**Límites:**

- No hay pruebas de contrato OpenAPI.
- No hay pruebas de validación de DTOs (salvo las que indirectamente ejecutan MockMvc).
- No hay pruebas de arquitectura (dependencias entre capas).
- No hay pruebas de paridad entre `test-schema.sql` y Flyway.
- No hay pruebas de los endpoints de borrado de sala, formatos públicos, cambio de contraseña ni Facebook OAuth.
- No hay medición de cobertura ni análisis estático.
- La suite PostgreSQL se omite silenciosamente fuera de Docker y CI no falla si se omite.

---

## 4. Defectos

### 4.1 Tabla resumen

| ID | Prioridad | Área | Defecto |
|---|---|---|---|
| D-01 | P1 | Seguridad / Usuarios | Cambio de contraseña sin longitud mínima/máxima |
| D-02 | P1 | Configuración / Despliegue | Perfil `dev` activo por defecto en el cambio local |
| D-03 | P1 | OAuth2 / Configuración | Scope de Facebook eliminado en el cambio local |
| D-04 | P2 | Swagger | Email verification documenta `PATH` pero usa query params |
| D-05 | P2 | Swagger / Reservas | Contrato de confirm/cancel desactualizado |
| D-06 | P2 | Errores HTTP | 401 y 403 usan esquemas distintos |
| D-07 | P2 | Errores HTTP | Faltan handlers para JSON malformado, multipart y constraint violations |
| D-08 | P2 | Swagger | Esquemas 200 y descripciones de acceso incorrectos en User/CinemaRoom |
| D-09 | P2 | Swagger / Auth | Refresh token documenta 400 pero responde 401 |
| D-10 | P2 | Salas | Borrar sala falla siempre que tenga asientos |
| D-11 | P2 | Funciones | Actualización con reservas activas devuelve 409 "ShowTime Already Exists" |
| D-12 | P2 | Seguridad / Formatos | `/api/formats/**` no está en `permitAll` |
| D-13 | P2 | Seguridad / Login | El rate limiter consume intentos en logins exitosos |
| D-14 | P2 | Pruebas / Migraciones | `test-schema.sql` diverge de Flyway |
| D-15 | P2 | Pruebas / CI | La suite PostgreSQL se omite sin Docker y CI no lo detecta |
| D-19 | P2 | Pagos / Reconciliación | `LIMIT 100` sin backoff puede inanir pendientes posteriores |
| D-20 | P2 | Salas / Validación | `seats` permite elemento `null` y el mapper lanza NPE |
| D-16 | P3 | Contrato API | `creatAt` es un typo público |
| D-17 | P3 | Contrato API | `languages` siempre vacío en salas |
| D-18 | P3 | Documentación | `ApiMovieDoc` dice filesystem pero se usa Cloudinary |

---

### D-01 · P1 · Cambio de contraseña sin política de longitud

**Evidencia**

- `src/main/java/com/jg/sistema/user/infrastructure/controller/dto/ChangeUserPasswordDto.java:5-9`: solo `@NotBlank` en `currentPassword`, `newPassword` y `confirmNewPassword`.
- `src/main/java/com/jg/sistema/user/infrastructure/controller/UserController.java:73`: el DTO se valida con `@Valid`, por lo que `@NotBlank` sí se aplica; el vacío está en la longitud.
- `src/main/java/com/jg/sistema/user/application/service/UserService.java:129-149`: valida contraseña actual, coincidencia y que no sea igual a la anterior; **no valida longitud**.
- `src/main/java/com/jg/sistema/user/infrastructure/controller/dto/UserRequestDTO.java:15` sí exige `@Size(min = 8, max = 72)` para el registro.
- `README.md:56` afirma: “Las contraseñas requieren 8–72 caracteres”.

**Impacto**

- Un usuario autenticado puede cambiar su contraseña a una de 1 carácter o a una de más de 72 bytes.
- Con BCrypt, las contraseñas largas pueden truncarse a 72 bytes, generando comportamiento confuso y posible colisión de credenciales.
- La documentación y la validación de registro contradicen el flujo de cambio de contraseña.
- Es un defecto de seguridad y de consistencia de negocio.

**Recomendación**

- Añadir `@Size(min = 8, max = 72)` a `newPassword` y `confirmNewPassword` en `ChangeUserPasswordDto`.
- Reforzar la regla en el servicio o en el dominio, no solo en el DTO, para que otros adaptadores no la eviten.
- Alinear el mensaje de error con el resto de validaciones (`MethodArgumentNotValidException`).
- Añadir prueba de límites: 7, 8, 72 y 73 caracteres.

**Dependencias:** ninguna.

**Prueba prioritaria:** `changePasswordRejectsTooShortAndTooLong` (MockMvc, autenticado; espera `400` y `ErrorResponse` con errores de campo).

[Continúa en la siguiente parte]

## Informe auditoría parte 2/9

[Informe de auditoría — parte 2/9]

### D-02 · P1 (riesgo de despliegue; no incidente demostrado) · Perfil `dev` activo por defecto en el cambio local

**Evidencia**

- `src/main/resources/application.yaml:62-64` (cambio local sin commit):

  ```yaml
  profiles:
    active:
      - dev
  ```

- `src/main/resources/db/demo/V1000__demo_catalog.sql:8,10` inserta usuarios de demostración (`admin@example.test`, `cliente@cinema.com`) con contraseña `{disabled}`.
- `README.md:26-30` describe el comportamiento “sin perfil y en `prod`” y separa `dev` como perfil opcional con catálogo de demostración.

**Impacto**

- No se demostró un incidente en producción; se clasifica como **riesgo alto de despliegue** porque el cambio local, si se commitea, activa `dev` en cualquier arranque sin variable explícita.
- Cualquier arranque sin `SPRING_PROFILES_ACTIVE` explícito activa `dev` y carga el catálogo de demostración.
- En un despliegue que no configure el perfil, se crean usuarios y datos de demo no deseados; el README y la operación esperada dejan de ser válidos.
- Puede enmascarar problemas de configuración de producción y contaminar una base real.
- Es un cambio funcional dentro de un diff que también contiene cambios cosméticos.

**Recomendación**

- Revertir el valor por defecto o reemplazarlo por una variable explícita, por ejemplo `SPRING_PROFILES_ACTIVE=${SPRING_PROFILES_ACTIVE:}`.
- Documentar que `dev` se activa solo con una variable o comando explícito.
- Añadir una prueba de contexto sin perfil que verifique que no se cargan datos de demo.
- Separar este cambio del diff cosmético de `pom.xml`/imports.

**Dependencias:** decisión de producto sobre el entorno local; no depende de otros hallazgos.

**Prueba prioritaria:** `defaultProfileDoesNotLoadDemoCatalog` (contexto sin perfil; verifica que no existan usuarios `admin@example.test`/`cliente@cinema.com` o que el perfil activo no sea `dev`).

---

### D-03 · P1 · Scope de Facebook eliminado en el cambio local

**Evidencia**

- Diff local de `src/main/resources/application.yaml`: se eliminó `scope: email,public_profile` de la registration de Facebook; el bloque actual solo conserva `client-id` y `client-secret` en `application.yaml:40-42`.
- `src/main/java/com/jg/sistema/auth/infrastructure/security/Oauth2SuccessHandler.java:26` pasa `user.getAttribute("email")` a `OAuthAccountService.issue(...)`.
- `src/main/java/com/jg/sistema/auth/application/service/OAuthAccountService.java:26` rechaza con `400` si `email` es nulo o vacío: `"Provider must supply a verified email"`.

**Impacto**

- Si Facebook está habilitado, el proveedor puede no devolver `email` si el scope no se solicita; el login OAuth2 falla con `400`.
- El cambio afecta solo a Facebook, pero el flujo es común con Google y la documentación no advierte la dependencia del scope.
- Es un defecto condicional: con `FACEBOOK_CLIENT_ID=disabled` no se manifiesta; al habilitar Facebook, sí.

**Recomendación**

- Restaurar `scope: email,public_profile` o declarar explícitamente el scope mínimo necesario y validarlo en el handler.
- Añadir una prueba de integración con un `OAuth2User` simulado sin email y con email para verificar el comportamiento.
- Documentar en README los scopes requeridos por proveedor.

**Dependencias:** configuración de la app de Facebook; no depende de otros hallazgos.

**Prueba prioritaria:** `facebookLoginRequiresEmailScope` (mock de OAuth2; sin email espera rechazo controlado, con email espera éxito).

---

### D-04 · P2 · Swagger de email declara `PATH` pero los endpoints usan query params

**Evidencia**

- `src/main/java/com/jg/sistema/auth/infrastructure/contract/ApiEmailDoc.java:18`: `@Parameter(in = ParameterIn.PATH, name = "email")` y `code`.
- `src/main/java/com/jg/sistema/auth/infrastructure/contract/ApiEmailDoc.java:30`: `@Parameter(in = ParameterIn.PATH, name = "email")` para resend.
- `src/main/java/com/jg/sistema/auth/infrastructure/controller/EmailController.java:24,31`: ambos métodos usan `@RequestParam String email` (y `code` en verify).

**Impacto**

- El OpenAPI generado muestra `/api/email/verify-email/{email}` o parámetros de path inexistentes; los clientes generados envían la petición mal.
- Los consumidores de Swagger UI no pueden probar los endpoints correctamente.
- Es un defecto de contrato con impacto directo en integración.

**Recomendación**

- Cambiar `ParameterIn.PATH` por `ParameterIn.QUERY` en ambos métodos.
- Añadir prueba de contrato que valide el JSON OpenAPI generado.

**Dependencias:** se puede corregir de forma independiente; si se adopta una prueba de contrato global, coordinarla con D-08/D-09.

**Prueba prioritaria:** `verifyEmailUsesQueryParameters` (assert sobre `/v3/api-docs`: no debe existir path parameter `email`; debe existir query parameter).

---

### D-05 · P2 · Contrato de confirm/cancel de reservas desactualizado

**Evidencia**

- `src/main/java/com/jg/sistema/booking/infrastructure/contract/ApiBookingDoc.java:110-118`: confirm se describe como “Confirm a pending booking and mark payment as complete”, solo documenta `200` y `404`.
- `src/main/java/com/jg/sistema/payments/application/PaymentService.java:90-96`: `reconcile` devuelve `409` si la reserva no está confirmada por Stripe: `"Stripe has not confirmed a payment for this reservation"`.
- `src/main/java/com/jg/sistema/booking/infrastructure/controller/BookingController.java:106-112`: confirm está restringido a `ADMIN` y delega en el caso de uso de reconciliación.
- `src/main/java/com/jg/sistema/booking/infrastructure/contract/ApiBookingDoc.java:96-108`: cancel documenta `400` “Booking already cancelled”.
- `src/main/java/com/jg/sistema/payments/application/PaymentService.java:98-111`: cancelar una reserva ya cancelada es idempotente y devuelve `200`; los conflictos reales son `409` (usada, función iniciada, estado no cancelable).

**Impacto**

- El contrato promete una operación de “marcar pago como completo” que el código ya no permite; un admin podría esperar un comportamiento que no existe.
- No se documenta el `409` de confirm, que es el resultado normal cuando Stripe aún no confirma.
- El `400` de cancel induce a manejar un código que el servidor no devuelve; el cliente puede tratar mal el `200` idempotente.
- Genera pruebas de integración y clientes con expectativas incorrectas.

**Recomendación**

- Actualizar la descripción de confirm: “Reconcilia el estado con Stripe; solo confirma si el pago es verificable”.
- Documentar `409` en confirm y `409` en cancel; eliminar el `400` de “already cancelled” o reemplazarlo por el comportamiento real.
- Añadir pruebas de contrato y de comportamiento para ambos códigos.

**Dependencias:** idealmente después de D-06/D-07 para que el esquema de error esté unificado.

**Prueba prioritaria:** `confirmUnpaidBookingReturns409` y `cancelAlreadyCancelledIsIdempotent` (MockMvc; validar cuerpo `ErrorResponse` y código).

---

### D-06 · P2 · 401 y 403 usan esquemas de error distintos

**Evidencia**

- `src/main/java/com/jg/sistema/auth/infrastructure/security/JwtAuthenticationEntryPoint.java:19-25` escribe:

  ```json
  {
    "error": "Unauthorized",
    "message": "Invalid or missing authentication token",
    "details": "..."
  }
  ```

- `src/main/java/com/jg/sistema/shared/infrastructure/controller/advice/ErrorResponse.java:3` define `(String error, Object message, int status)`.
- `src/main/java/com/jg/sistema/shared/infrastructure/controller/advice/GlobalExceptionHandler.java:132-140` devuelve `ErrorResponse` para `403` (`AuthorizationDeniedException`).

**Impacto**

- Un cliente que parsea `ErrorResponse` recibe `details` en 401 y `status` en 403; no puede usar un único modelo.
- Dificulta el manejo consistente de sesión expirada vs permisos insuficientes.
- Afecta la documentación OpenAPI, que declara `ErrorResponse` para ambos.

**Recomendación**

- Serializar el 401 con el mismo `ErrorResponse` (por ejemplo, inyectando `ObjectMapper` en el entry point).
- Añadir un `AccessDeniedHandler` explícito si se requiere 403 uniforme a nivel de filtro.
- Documentar ambos esquemas en OpenAPI y añadir prueba de contrato.

**Dependencias:** base para D-07 y para las pruebas de contrato de D-04/D-05/D-08/D-09.

**Prueba prioritaria:** `unauthenticatedAndForbiddenUseErrorResponseSchema` (assert de campos `error`, `message`, `status` en 401 y 403).

---

### D-07 · P2 · Faltan handlers para JSON malformado, multipart y constraint violations

**Evidencia**

- `src/main/java/com/jg/sistema/shared/infrastructure/controller/advice/GlobalExceptionHandler.java` registra handlers para `ResponseStatusException`, `IllegalArgumentException`, `MethodArgumentTypeMismatchException`, `DataIntegrityViolationException`, `MethodArgumentNotValidException`, excepciones de dominio, `NoResourceFoundException`, etc., pero **no** para:
  - `HttpMessageNotReadableException`
  - `MultipartException`
  - `ConstraintViolationException`
  - `MissingServletRequestParameterException`
- `src/main/resources/application.yaml:6-8` activa `spring.jackson.deserialization.fail-on-unknown-properties: true`, lo que hace frecuente el error de propiedad desconocida.
- `target/surefire-reports/TEST-com.jg.sistema.BookingPaymentTests.xml` registra el `WARN` de `HttpMessageNotReadableException` resuelto por `DefaultHandlerExceptionResolver`.

**Impacto**

- Los errores de JSON malformado no usan el esquema `ErrorResponse`; el cliente recibe el formato por defecto de Spring.
- Los errores de multipart (por ejemplo, archivo demasiado grande o parte faltante) pueden terminar en 500 o en un cuerpo inconsistente.
- Las violaciones de constraints a nivel de método/parámetro no se mapean a 400 con el formato del proyecto.
- La documentación Swagger declara `ErrorResponse` para 400, pero no siempre es cierto.

**Recomendación**

- Añadir handlers explícitos para `HttpMessageNotReadableException`, `MultipartException`, `ConstraintViolationException`, `MissingServletRequestParameterException` y `HttpMediaTypeNotSupportedException`.
- Devolver `400` con `ErrorResponse` y mensajes sanitizados (sin exponer detalles internos de Jackson).
- Añadir pruebas de JSON con propiedad desconocida, multipart inválido y parámetro faltante.

**Dependencias:** después de D-06 para reutilizar el modelo de error.

**Prueba prioritaria:** `malformedJsonReturns400ErrorResponse` (enviar `{"seats":...}` a un DTO que no lo admite; esperar `400` y `ErrorResponse`).

[Continúa en la siguiente parte]

## Informe auditoría parte 3/9

[Informe de auditoría — parte 3/9]

### D-08 · P2 · Esquemas 200 y descripciones de acceso incorrectos en User/CinemaRoom

**Evidencia**

- `src/main/java/com/jg/sistema/user/infrastructure/contract/ApiUserDoc.java:24-26` declara `200` con `ApiResponseDTO` para `getAllUsers()`, pero `UserController.java:37-42` devuelve `List<UserResponseDTO>`.
- `ApiUserDoc.java:38-40` declara `200` con `ApiResponseDTO` para `getUserById()`, pero `UserController.java:47-49` devuelve `UserResponseDTO`.
- `ApiUserDoc.java:27,41` documenta `400` “User not found”; el handler real devuelve `404` (`GlobalExceptionHandler.java:72-79`).
- `src/main/java/com/jg/sistema/cinema_room/infrastructure/contract/ApiCinemaRoomDoc.java:24-26` declara `200` con `ApiResponseDTO` para la lista, pero el controlador devuelve `List<CinemaRoomResponseDto>`.
- `ApiCinemaRoomDoc.java:35-37` declara `200` con `ApiResponseDTO` para `getCinemaRoomById`, pero devuelve `CinemaRoomResponseDto`.
- `ApiCinemaRoomDoc.java:22,33` describen los GET como “only accessible by admin users”; `CinemaRoomController.java:33-43` no tiene `@PreAuthorize` y `SecurityConfig.java:51` permite `/api/cinema-rooms/**` sin autenticación.

**Impacto**

- Los clientes generados desde OpenAPI tipan mal las respuestas (esperan un objeto genérico en lugar de la lista/DTO real).
- Los códigos y descripciones de acceso inducen a implementar autenticación donde no se requiere, o a asumir 400 donde hay 404.
- Es un defecto de contrato, no solo cosmético.

**Recomendación**

- Corregir los `@Schema(implementation = ...)` para listas y DTOs reales (`@ArraySchema` cuando corresponda).
- Cambiar `400` por `404` en User.
- Aclarar en las descripciones qué GET son públicos y cuáles requieren admin, y alinear `@PreAuthorize`/`SecurityConfig` con esa decisión.
- Añadir prueba de contrato que compare el OpenAPI con las firmas de los controladores.

**Dependencias:** D-06/D-07 para el esquema de error; D-12 para la decisión de acceso a catálogos.

**Prueba prioritaria:** `userAndRoom200SchemasMatchControllers` (assert sobre `/v3/api-docs`).

---

### D-09 · P2 · Refresh token documenta 400 pero responde 401

**Evidencia**

- `src/main/java/com/jg/sistema/auth/infrastructure/contract/ApiAuthDoc.java:49-51` documenta `400` “Refresh token expired”.
- `src/main/java/com/jg/sistema/auth/application/service/RefreshTokenService.java:58-62` lanza `RefreshTokenExpiredException` cuando expiró.
- `src/main/java/com/jg/sistema/shared/infrastructure/controller/advice/GlobalExceptionHandler.java:278-286` mapea `RefreshTokenExpiredException` a `401`.

**Impacto**

- El cliente puede interpretar el 401 como “credenciales inválidas” en lugar de “refresh token expirado”, o viceversa.
- El contrato no coincide con el comportamiento; las pruebas de integración basadas en Swagger fallan.
- Afecta la renovación de sesión, un flujo crítico.

**Recomendación**

- Cambiar el `400` documentado por `401`.
- Mantener `404` para token no encontrado, que sí coincide.
- Añadir prueba de contrato y de comportamiento para token expirado/inexistente.

**Dependencias:** D-06 para el cuerpo de error.

**Prueba prioritaria:** `refreshExpiredReturns401` (MockMvc; validar `ErrorResponse`).

---

### D-10 · P2 · Borrar sala falla siempre que tenga asientos

**Evidencia**

- `src/main/java/com/jg/sistema/cinema_room/application/service/CinemaRoomService.java:91-96`:

  ```java
  public void deleteCinemaRoomById(UUID id) {
      cinemaRoomRepository.findById(id).orElseThrow(...);
      cinemaRoomRepository.deleteById(id);
  }
  ```

- `src/main/resources/db/migration/V1__cinema_schema.sql:9-10`: `seats.room_id UUID NOT NULL REFERENCES cinema_rooms` y `show_times.cinema_room_id UUID REFERENCES cinema_rooms`.
- `src/test/resources/test-schema.sql:8-9` replica las mismas FK.
- `CinemaRoomRequestDto.java:18-19` exige `@NotEmpty List<SeatRequestDto> seats`; todas las salas creadas por la API tienen asientos.
- `GlobalExceptionHandler.java:48-56` convierte la violación de integridad en `409` genérico “Data Integrity Violation”.

**Impacto**

- El endpoint de borrado es inutilizable para cualquier sala creada por la aplicación.
- El cliente recibe un 409 genérico, no una explicación de que debe eliminar asientos/funciones primero.
- Si se intenta “arreglar” borrando asientos en cascada sin considerar `show_times`/`bookings`, se puede perder historial.

**Recomendación**

- Decidir la regla de negocio:
  - **Bloquear** con `409` explícito si existen funciones o reservas, y permitir borrar solo salas sin dependencias; o
  - **Cascada controlada** de asientos solo si no hay funciones/reservas, con transacción y validaciones.
- Añadir un método de repositorio para contar dependencias y un mensaje de error específico.
- Probar sala con asientos, sala con funciones y sala vacía.

**Dependencias:** decisión de producto; coordinación con D-11 (funciones) y con el modelo de historial.

**Prueba prioritaria:** `deleteRoomWithSeatsReturns409OrCascades` (definir expectativa; validar que no se rompe la FK y que el mensaje es claro).

---

### D-11 · P2 · Actualización de función con reservas activas devuelve 409 "ShowTime Already Exists"

**Evidencia**

- `src/main/java/com/jg/sistema/show_time/application/service/ShowTimeService.java:93`:

  ```java
  if (coordination.hasBookings(id))
      throw new ShowTimeAlreadyExistException("Cannot reschedule a showtime with active reservations");
  ```

- `src/main/java/com/jg/sistema/shared/infrastructure/controller/advice/GlobalExceptionHandler.java:251-275` agrupa `ShowTimeAlreadyExistException` con errores de tiempo y devuelve `409` con título `"ShowTime Already Exists"`.

**Impacto**

- El mensaje “ya existe” es engañoso: el problema no es duplicación, sino que la función tiene reservas activas.
- El cliente no puede distinguir “conflicto de horario” de “función con reservas”; dificulta la UX y el manejo automático.
- Puede inducir a reintentar la operación o a modificar datos incorrectos.

**Recomendación**

- Crear una excepción específica, por ejemplo `ShowTimeHasActiveBookingsException`, y mapearla a `409` con título `"ShowTime Has Active Bookings"`.
- Mantener `ShowTimeAlreadyExistException` solo para duplicados reales.
- Añadir prueba de actualización con reserva activa.

**Dependencias:** ninguna funcional; coordinable con D-05.

**Prueba prioritaria:** `updateShowtimeWithActiveBookingReturnsSpecificConflict` (assert del título/mensaje, no solo del código).

---

### D-12 · P2 · `/api/formats/**` no está en `permitAll`

**Evidencia**

- `src/main/java/com/jg/sistema/auth/infrastructure/config/SecurityConfig.java:36-53` permite `/api/cinemas/**`, `/api/movies/**`, `/api/show-times/**`, `/api/seats/**`, `/api/cinema-rooms/**`, etc., pero **no** `/api/formats/**`.
- `src/main/java/com/jg/sistema/cinema/infrastructure/controller/FormatController.java:22` mapea `api/formats`; los GET en `:28` y `:36` no tienen `@PreAuthorize`.
- `ApiFormatDoc.java` no declara `@SecurityRequirement` y describe los GET como catálogo público.

**Impacto**

- Un cliente anónimo que consulta formatos recibe 401, aunque el contrato y el controlador sugieren que es público.
- Si el frontend necesita formatos para el catálogo, falla antes de autenticarse.
- La política de acceso no está alineada entre configuración, controlador y documentación.

**Recomendación**

- Si los GET son públicos, añadir `/api/formats/**` a `permitAll` (o solo los GET con `requestMatchers(HttpMethod.GET, ...)`).
- Si deben ser privados, añadir `@PreAuthorize` y documentar 401.
- Probar GET sin token y con token.

**Dependencias:** D-08 para la documentación de acceso.

**Prueba prioritaria:** `formatsArePublicForCatalog` (GET `/api/formats` sin token; esperar `200`).

---

### D-13 · P2 · El rate limiter consume intentos en logins exitosos

**Evidencia**

- `src/main/java/com/jg/sistema/auth/application/service/AuthenticationService.java:37` llama a `limiter.check("login:"+email, 10, Duration.ofMinutes(15))` **antes** de validar credenciales.
- `src/main/java/com/jg/sistema/auth/application/service/AuthRateLimiter.java:25-37` incrementa `attempts` en cada llamada (`UPDATE ... attempts=attempts+1`) y lanza `429` cuando supera el límite.
- El README (`README.md:60`) describe “10 intentos por correo cada 15 minutos”, lo que sugiere intentos fallidos, no logins exitosos.

**Impacto**

- Un usuario que inicia sesión 10 veces en 15 minutos (por ejemplo, en pruebas o cambio de dispositivo) queda bloqueado aunque todas hayan sido exitosas.
- El límite protege contra fuerza bruta, pero penaliza el uso legítimo.
- Puede afectar demos y pruebas de carga.

**Recomendación**

- Separar `check` (solo lectura/verificación) de `recordFailure` (incremento).
- Incrementar solo en credenciales inválidas, usuario inactivo/no verificado o token inválido.
- Alternativamente, resetear el bucket tras un login exitoso, con cuidado de no abrir una ventana de fuerza bruta.
- Añadir prueba de 11 logins exitosos y 11 fallidos.

**Dependencias:** diseño atómico del rate limiter; coordinar con D-06/D-07 para el 429.

**Prueba prioritaria:** `successfulLoginsDoNotConsumeRateLimit` (11 logins correctos; esperar `200`, no `429`).

---

### D-14 · P2 · `test-schema.sql` diverge de Flyway

**Evidencia**

- `src/test/resources/test-schema.sql:6` crea `cinemas` sin el índice único `cinema_name_unique` que sí existe en `V1__cinema_schema.sql:7`.
- `test-schema.sql:10` crea `movies` sin el índice único `movie_title_unique` que sí existe en `V1__cinema_schema.sql:12`.
- `test-schema.sql` es una copia manual del esquema; no se genera desde Flyway.
- `V1__cinema_schema.sql:9-10,22` usa constraints únicos sin nombre para salas/asientos/email; `test-schema.sql` replica algunos, pero no todos los índices funcionales.

**Impacto**

- Las pruebas H2 pueden aceptar títulos de película o nombres de cine duplicados que producción rechaza.
- Los tests de integración no validan el esquema real; la suite PostgreSQL (que sí usa Flyway) es la única que lo hace, y se omite sin Docker.
- Aumenta el riesgo de que un cambio de migración rompa producción sin que H2 lo detecte.

**Recomendación**

- Ejecutar Flyway también en el perfil de test H2 (con un esquema compatible), o generar el esquema de test desde las migraciones.
- Si se mantiene el SQL manual, añadir una prueba de paridad que compare tablas, columnas, constraints e índices con Flyway.
- Añadir casos de duplicado de título/nombre en H2.

**Dependencias:** D-15 (suite PostgreSQL/CI) y estrategia de pruebas.

**Prueba prioritaria:** `testSchemaMatchesFlyway` (comparación de metadatos o arranque H2 con Flyway).

[Continúa en la siguiente parte]

## Informe auditoría parte 4/9

[Informe de auditoría — parte 4/9]

### D-15 · P2 · La suite PostgreSQL se omite sin Docker y CI no lo detecta

**Evidencia**

- `src/test/java/com/jg/sistema/PostgresBookingTests.java:10`: `@Testcontainers(disabledWithoutDocker = true)`.
- `target/surefire-reports/TEST-com.jg.sistema.PostgresBookingTests.xml`: `Tests run: 22, Failures: 0, Errors: 0, Skipped: 22`.
- `.github/workflows/ci.yml:18-19`: solo ejecuta `bash mvnw -B clean verify`; no verifica `Skipped == 0` ni separa la suite PostgreSQL.
- `README.md:157-159` afirma que con Docker se ejecuta la misma suite contra PostgreSQL/Redis y que GitHub Actions ejecuta ambas.

**Impacto**

- En local o en un runner sin Docker, el build queda verde aunque la suite de integración real no haya corrido.
- La afirmación del README no se cumple si Docker falla silenciosamente.
- Los cambios de migración/Flyway pueden pasar CI sin validación PostgreSQL.

**Recomendación**

- En CI, ejecutar la suite PostgreSQL en un job dedicado con Docker y **fallar** si se omite.
- En local, permitir el skip solo con una variable explícita y mostrar un resumen claro.
- Añadir un check post-build que falle si `Skipped > 0` en el job de integración.
- Mantener H2 para pruebas rápidas, pero no como sustituto de la suite real.

**Dependencias:** CI, Docker, D-14.

**Prueba prioritaria:** `postgresSuiteIsNotSkippedInCi` (script/check que inspecciona Surefire y falla si hay skipped en el job de integración).

---

### D-19 · P2 · El reconciliador `LIMIT 100` sin backoff puede inanir pendientes posteriores

**Evidencia**

- `src/main/java/com/jg/sistema/payments/application/PaymentService.java:186-195`: el job programado consulta como máximo 100 reservas:

  ```sql
  ... ORDER BY b.creat_at LIMIT 100
  ```

- `:190-194`: itera y captura cualquier excepción con `log.warn`, sin actualizar un timestamp de reintento ni sacar la fila de la cabeza de la cola.
- No hay columna `last_attempt_at`, `next_attempt_at` ni contador de fallos en `payment_attempts`/`bookings` para priorizar o espaciar reintentos.

**Impacto**

- Si las 100 reservas más antiguas fallan de forma persistente (por ejemplo, Stripe no responde o hay un dato corrupto), el `LIMIT 100` se llena siempre con las mismas filas.
- Las reservas más nuevas —incluidas devoluciones y cancelaciones— no entran en la ventana de reconciliación y pueden quedar atascadas.
- No es una pérdida de datos demostrada, pero es un defecto operativo de progreso y de recuperación.
- La captura de excepciones evita que el job muera, pero también oculta la falta de avance.

**Recomendación**

- Añadir `last_attempt_at`, `next_attempt_at` y `attempts` a `payment_attempts` (o una tabla de trabajo dedicada).
- Ordenar por `next_attempt_at NULLS FIRST` y actualizar el timestamp con backoff exponencial al fallar.
- Usar keyset pagination o un cursor para no depender de las primeras 100 filas.
- Alertar si una fila supera N reintentos o si el job procesa 100 y todos fallan.
- Añadir una prueba con 101 pendientes y los 100 primeros fallando.

**Dependencias:** migración Flyway; coordinable con M-01 (mover SQL a repositorio) y D-14.

**Prueba prioritaria:** `reconcilerDoesNotStarveBeyondFirst100` (crear 101 pendientes, hacer fallar los 100 más antiguos y verificar que la #101 se procesa en una ventana posterior).

---

### D-20 · P2 · `seats` permite elemento `null` y el mapper lanza NPE

**Evidencia**

- `src/main/java/com/jg/sistema/cinema_room/infrastructure/controller/dto/CinemaRoomRequestDto.java:18-19`:

  ```java
  @NotEmpty(message = "List of seat is required")
  @Valid List<@Valid SeatRequestDto> seats
  ```

  Falta `@NotNull` en el elemento de la lista.
- `src/main/java/com/jg/sistema/cinema_room/infrastructure/persistence/mapper/CinemaRoomMapper.java:62-68` hace `dto.seats().stream().map(SeatMapper::toDomain)`.
- `src/main/java/com/jg/sistema/cinema_room/infrastructure/persistence/mapper/SeatMapper.java:39-46` desreferencia `seat.number()`, `seat.rowLetter()`, etc. sin comprobar `null`.
- `src/main/java/com/jg/sistema/cinema_room/infrastructure/controller/CinemaRoomController.java:48-50` valida con `@Valid` y vuelve a mapear los asientos.
- `plan/null-seat-probe.log` (evidencia de Codex, JShell con Hibernate Validator real): `VIOLATIONS=0` y `MAPPING_OR_SERVICE_DEREFERENCE=NullPointerException`.

**Impacto**

- Un request administrativo como `{"cinemaId":"...","name":"Sala","seats":[null]}` pasa la validación y termina en `500`/NPE en lugar de `400`.
- Rompe el contrato de errores y la experiencia de administración.
- No se demostró corrupción de datos: el fallo ocurre antes de persistir, pero el endpoint no es robusto.
- La doble conversión de asientos (mapper + controlador) aumenta el riesgo y el costo.

**Recomendación**

- Cambiar a `List<@NotNull(message = "Seat cannot be null") @Valid SeatRequestDto> seats`.
- Añadir una validación defensiva en `CinemaRoomService.createCinemaRoom` para listas con `null`.
- Eliminar la conversión duplicada de asientos en el controlador o en el mapper, no en ambos.
- Probar `seats:[null]` por HTTP y esperar `400` con `ErrorResponse`.

**Dependencias:** D-07 para el cuerpo de error consistente.

**Prueba prioritaria:** `nullSeatElementReturns400` (MockMvc; request admin con `seats:[null]`; esperar `400`, no `500`).

---

### D-16 · P3 · `creatAt` es un typo público

**Evidencia**

- `src/main/java/com/jg/sistema/booking/infrastructure/controller/dto/BookingResponseDto.java:20`: `LocalDateTime creatAt`.
- `src/main/java/com/jg/sistema/booking/domain/model/Booking.java:19`: `LocalDateTime creatAt`.
- `src/main/java/com/jg/sistema/booking/infrastructure/persistence/entities/BookingEntity.java:48`: `private LocalDateTime creatAt;`.
- `V1__cinema_schema.sql:16`: columna `creat_at`.
- `BookingMapper.java:86` lo expone tal cual.

**Impacto**

- El JSON público contiene `creatAt` en lugar de `createdAt`; es un error ortográfico visible para clientes.
- Corregirlo es un cambio incompatible; requiere versionado o alias.
- Afecta documentación, SDKs y pruebas.

**Recomendación**

- Planificar renombrado a `createdAt` con periodo de compatibilidad: exponer ambos o usar `@JsonProperty`/`@JsonAlias`.
- Migrar la columna con una migración Flyway si se desea consistencia total.
- Documentar el cambio en README/CHANGELOG.

**Dependencias:** coordinación con clientes; no urgente.

**Prueba prioritaria:** `bookingResponseExposesCreatedAtAlias` (verificar compatibilidad durante la transición).

---

### D-17 · P3 · `languages` siempre vacío en salas

**Evidencia**

- `src/main/java/com/jg/sistema/cinema_room/infrastructure/controller/dto/CinemaRoomResponseDto.java:6-12` incluye `Set<String> languages`.
- `src/main/java/com/jg/sistema/cinema_room/infrastructure/persistence/mapper/CinemaRoomMapper.java:51`: `Set<String> languages = Collections.emptySet();`.
- No hay campo/relación de idiomas en `CinemaRoomEntity` ni en el esquema.

**Impacto**

- El API expone un campo que siempre devuelve `[]`; los clientes pueden interpretarlo como “sin idiomas” en lugar de “no implementado”.
- Genera deuda de contrato y posibles decisiones de UI incorrectas.

**Recomendación**

- Implementar el dato (entidad, migración, mapper) o eliminar el campo del DTO y del contrato.
- Si se mantiene, documentar que está reservado y no implementado.

**Dependencias:** decisión de producto.

**Prueba prioritaria:** `roomResponseLanguagesIsPopulatedOrAbsent` (según la decisión).

---

### D-18 · P3 · `ApiMovieDoc` dice filesystem pero se usa Cloudinary

**Evidencia**

- `src/main/java/com/jg/sistema/movie/infrastructure/contract/ApiMovieDoc.java:52-53`: “the poster will be saved in the file system”.
- `src/main/java/com/jg/sistema/movie/application/service/MovieService.java:105-114`: usa `cloudStorePort.upload(...)` con `folder`, `format`, `quality`.
- `src/main/java/com/jg/sistema/movie/infrastructure/persistence/CloudinaryAdapter.java:18-22`: implementación Cloudinary.

**Impacto**

- La documentación indujo a creer que el póster se guarda localmente; los operadores pueden buscar archivos que no existen.
- Afecta configuración, backups y limpieza de assets.

**Recomendación**

- Actualizar la descripción a Cloudinary y documentar `CLOUDINARY_URL`, carpeta y ciclo de vida.
- Añadir una nota sobre fallback/errores de subida.

**Dependencias:** M-06/M-16.

**Prueba prioritaria:** `openApiMovieDescriptionMentionsCloudinary` (contract test simple).

---

## 5. Mejoras

> Estas no son fallas funcionales demostradas; son deuda técnica, rendimiento, mantenibilidad o documentación. Se priorizan después de los defectos.

### M-01 · P3 · SQL y `JdbcTemplate` en la capa de aplicación

**Evidencia**

- `src/main/java/com/jg/sistema/payments/application/PaymentService.java:24` inyecta `JdbcTemplate` y ejecuta SQL directo en `:36`, `:84`, `:102`, `:122`, `:189`.
- `src/main/java/com/jg/sistema/auth/application/service/AuthRateLimiter.java:22-35` hace SQL de `auth_limits`.
- `src/main/java/com/jg/sistema/auth/application/service/OAuthAccountService.java:28,34` consulta/inserta `oauth_identities`.
- `src/main/java/com/jg/sistema/auth/infrastructure/persistence/MailOutbox.java:23,30` usa SQL directo.
- `src/main/java/com/jg/sistema/shared/infrastructure/persistence/JdbcCoordination.java:14` concatena nombres de tabla en SQL.

**Impacto**

- La capa de aplicación conoce detalles de persistencia; se rompe la separación hexagonal.
- Difícil de testear sin base de datos y de portar a otro motor.
- `JdbcCoordination` concatena `table` en SQL; aunque los valores son internos, es un patrón a encapsular.

**Recomendación**

- Mover SQL a adaptadores de persistencia (`PaymentRepository`, `RateLimitRepository`, `OAuthIdentityRepository`, `MailOutboxRepository`).
- Exponer puertos de aplicación con operaciones de negocio, no SQL.
- Mantener transacciones en la capa de aplicación, pero sin SQL.

**Dependencias:** puede solaparse con D-10/D-13; hacer después de estabilizar comportamiento.

**Verificación:** tests de integración existentes siguen verdes; no cambia el contrato HTTP.

[Continúa en la siguiente parte]

## Informe auditoría parte 5/9

[Informe de auditoría — parte 5/9]

### M-02 · P3 · El filtro JWT parsea el token tres veces y consulta la BD dos veces

**Evidencia**

- `src/main/java/com/jg/sistema/auth/infrastructure/config/JwtAuthenticationFilter.java:38` `validateToken(token)` parsea y verifica.
- `:39` `extractSubject(token)` vuelve a parsear.
- `:42` `extractAllClaims(token)` vuelve a parsear.
- `:41` `loadUserByUsername(userEmail)` consulta usuarios/roles.
- `:44` `users.sessionVersion(userEmail)` consulta de nuevo.

**Impacto**

- Costo innecesario de CPU y BD en cada request autenticado.
- Más puntos de fallo y duplicación de lógica.

**Recomendación**

- Parsear una sola vez (`Claims claims = jwtService.parse(token)`), extraer subject/version/roles del mismo objeto.
- Cargar usuario y `sessionVersion` en una sola consulta o cachear por request.
- Añadir prueba de que un token inválido no llega a la BD.

**Dependencias:** M-01 si se mueve la consulta a repositorio.

**Verificación:** benchmark simple o contador de invocaciones en test.

---

### M-03 · P3 · Asociaciones EAGER en `ShowTimeEntity`

**Evidencia**

- `src/main/java/com/jg/sistema/show_time/infrastructure/persistence/entities/ShowTimeEntity.java:23-25`: `@ManyToOne(fetch = FetchType.EAGER)` para `format`.
- `:27-31`: `movie` y `cinemaRoom` usan el `FetchType` por defecto (`EAGER` en `@ManyToOne`).
- `ShowTimeMapper.java:18-27` mapea todo el grafo a dominio en cada consulta.

**Impacto**

- Sobrelectura y posibles N+1 en listados de funciones.
- El EAGER de `format` se añadió probablemente para evitar `LazyInitializationException`, pero penaliza todas las consultas.

**Recomendación**

- Cambiar a `LAZY` y usar `JOIN FETCH`/`EntityGraph` en las consultas que necesitan el grafo.
- O usar proyecciones DTO para listados.
- Medir con `spring.jpa.show-sql` o un test de número de consultas.

**Dependencias:** M-02/M-05 si se optimiza el mapper.

**Verificación:** test de conteo de queries o profiling.

---

### M-04 · P3 · `@Data` en entidades JPA

**Evidencia**

- `src/main/java/com/jg/sistema/user/infrastructure/persistence/entities/UserEntity.java:17`: `@Data`.
- `src/main/java/com/jg/sistema/user/infrastructure/persistence/entities/RoleEntity.java:13`: `@Data`.
- `UserEntity` contiene `password` y `roles` (`:30-38`).

**Impacto**

- `toString()` puede exponer la contraseña y forzar la carga de `roles` (Lazy) fuera de sesión.
- `equals`/`hashCode` incluyen campos mutables y relaciones, con riesgo en colecciones.
- Es una mala práctica conocida en JPA.

**Recomendación**

- Usar `@Getter`/`@Setter` y, si se necesita `toString`, excluir `password` y relaciones.
- Implementar `equals/hashCode` por ID de negocio o no implementarlos.
- Añadir un test que verifique que `toString` no contiene la contraseña.

**Dependencias:** ninguna.

**Verificación:** test de `toString` y revisión de logs.

---

### M-05 · P3 · `MovieMapper.functions` es O(n²)

**Evidencia**

- `src/main/java/com/jg/sistema/movie/infrastructure/persistence/mapper/MovieMapper.java:86-100`: agrupa por `cinemaId` y luego, por cada cine, vuelve a filtrar toda la lista `showTimes`.

**Impacto**

- Con muchas funciones por película, el costo crece cuadráticamente.
- Afecta el listado de películas, que ya hace consultas adicionales.

**Recomendación**

- Agrupar directamente en un `Map<UUID, List<ShowTime>>` y mapear cada entrada.
- Evitar `keySet().stream()` y el filtrado repetido.

**Dependencias:** M-03 si se cambia la carga de datos.

**Verificación:** test de rendimiento o benchmark con 1k funciones.

---

### M-06 · P3 · Cloudinary sin borrado/limpieza de pósters

**Evidencia**

- `src/main/java/com/jg/sistema/movie/infrastructure/persistence/CloudinaryAdapter.java:18-22` solo implementa `upload`.
- `src/main/java/com/jg/sistema/movie/application/service/MovieService.java:58-71`: sube el póster en `:58` y recién después guarda la película en `:71`; si el guardado/commit falla, el asset queda huérfano.
- `src/main/java/com/jg/sistema/movie/application/service/MovieService.java:81-94`: en update sube el nuevo póster en `:81` y guarda en `:94`, sin compensación si el commit falla.
- `src/main/java/com/jg/sistema/movie/application/service/MovieService.java:81` reemplaza `posterUrl` al actualizar, sin borrar el asset anterior.
- No hay endpoint de borrado de película ni job de limpieza.

**Impacto**

- Assets huérfanos y costo de almacenamiento.
- Imágenes antiguas pueden quedar accesibles si la URL se filtró.
- La subida externa ocurre antes del commit de BD; no hay compensación ni outbox de borrado, por lo que un fallo de persistencia deja basura consistente en Cloudinary.

**Recomendación**

- Añadir `delete` al puerto `CloudStorePort` y llamarlo al reemplazar/eliminar.
- Si no se puede borrar de inmediato, programar limpieza y registrar URLs; usar un outbox de compensación para fallos post-subida.
- Subir después de validar y, si el guardado falla, borrar el asset en un `finally`/evento.
- Documentar la política de retención.

**Dependencias:** M-16.

**Verificación:** test con adaptador fake que cuente uploads/deletes.

---

### M-07 · P3 · Rutas no REST en `MovieController`

**Evidencia**

- `src/main/java/com/jg/sistema/movie/infrastructure/controller/MovieController.java:77`: `@PostMapping(value = "/create", ...)`.
- `:85`: `@PutMapping(value = "/update/{id}", ...)`.
- El resto del proyecto usa `POST /api/movies` y `PUT /api/movies/{id}`.

**Impacto**

- Inconsistencia de API y fricción para clientes.
- Duplica convenciones y complica el versionado.

**Recomendación**

- Migrar a `POST /api/movies` y `PUT /api/movies/{id}` con `multipart/form-data`.
- Mantener alias temporal si hay clientes.

**Dependencias:** coordinación con frontend; D-16 si se versiona.

**Verificación:** contract test de rutas.

---

### M-08 · P3 · Faltan contratos para ShowTime/Payment/OAuth y metadatos OpenAPI

**Evidencia**

- `src/main/java/com/jg/sistema/show_time/infrastructure/controller/ShowTimeController.java:28` no implementa una interfaz de contrato; no hay `ApiShowTimeDoc`.
- `src/main/java/com/jg/sistema/payments/infrastructure/PaymentController.java:11` usa una anotación `@Operation` inline, no un contrato completo.
- `src/main/java/com/jg/sistema/shared/infrastructure/config/OpenApiConfig.java:13-20` solo define título, descripción, versión y esquema bearer; no hay servidores, tags globales ni ejemplos.
- Los contratos existentes no declaran `@SecurityRequirement` de forma uniforme (`ApiFormatDoc` no lo tiene, `ApiUserDoc` sí).

**Impacto**

- OpenAPI incompleto para varios módulos; los clientes generados no cubren todo.
- Inconsistencia de seguridad documentada.

**Recomendación**

- Crear `ApiShowTimeDoc`, `ApiPaymentDoc` y `ApiOAuthDoc`.
- Estandarizar `@SecurityRequirement` por interfaz y `@ApiResponse` de error.
- Añadir `servers`, tags y ejemplos.

**Dependencias:** D-04/D-05/D-08/D-09.

**Verificación:** OpenAPI contiene todos los endpoints y esquemas.

---

### M-09 · P3 · OTP almacenado en texto plano

**Evidencia**

- `src/main/java/com/jg/sistema/auth/domain/model/EmailVerification.java:9`: `String code`.
- `src/main/java/com/jg/sistema/auth/application/service/EmailService.java:43-50` guarda el código tal cual.
- `V1__cinema_schema.sql:22`: `code VARCHAR(255)`.
- En contraste, `oauth_codes` usa `code_hash` (`V1__cinema_schema.sql:24`).

**Impacto**

- Si se filtra la BD, los OTP son utilizables hasta expirar (5 minutos) y permiten verificar cuentas.
- Un dump/log con `code` expone el secreto.

**Recomendación**

- Guardar `hash(code + pepper)` y comparar en tiempo constante.
- No loguear el código; limitar intentos (ya existe `limiter.check`).
- Migrar la columna a `code_hash`.

**Dependencias:** migración Flyway; coordinar con D-14.

**Verificación:** test de que la BD no contiene el código en claro.

---

### M-10 · P3 · Índices duplicados en V1001

**Evidencia**

- `V1__cinema_schema.sql:9-10` crea constraints únicos para `cinema_rooms(cinema_id,name)`, `seats(room_id,row,number)` y `seats(room_id,pos_x,pos_y)`.
- `V1__cinema_schema.sql:22` crea `email_verifications.email UNIQUE`; `:1` crea `roles.name UNIQUE`.
- `V1001__upgrade_baselined_legacy_schema.sql:68-72` crea índices únicos `legacy_room_name_unique`, `legacy_seat_label_unique`, `legacy_seat_position_unique`, `legacy_verification_email_unique`, `legacy_role_name_unique`.
- En una base nueva, esos índices duplican los constraints de V1; en una base legacy, pueden duplicar los de Hibernate.

**Impacto**

- Índices redundantes: más espacio, escrituras más lentas y ruido en el esquema.
- Confusión en diagnósticos de rendimiento.

**Recomendación**

- Eliminar los `legacy_*` si V1 ya cubre el caso, o crearlos solo cuando no exista un constraint equivalente.
- Añadir una prueba de introspección de índices.

**Dependencias:** D-14.

**Verificación:** consulta a `pg_indexes` sin duplicados.

---

### M-11 · P3 · Código muerto e imports sin uso

**Evidencia**

- `src/main/java/com/jg/sistema/shared/infrastructure/util/PaginationUtils.java` no tiene usos (`PaginationUtils.` no aparece en `src`).
- `BookingController.java:13` y `MovieController.java:14` importan `PaginationUtils` sin usarlo.
- `BookingService.java:148-150` `getAllBookings()` y `:154-156` `getBookings()` hacen lo mismo; `getBookings()` no se usa fuera de la interfaz.
- `BookingService.java:188-193` `getBookingsByUserId()` no se usa fuera de la interfaz.
- `AuthenticationService.java:11` importa `AuthResponseDto` sin usarlo.

**Impacto**

- Ruido, confusión y mantenimiento innecesario.
- Métodos duplicados pueden divergir.

**Recomendación**

- Eliminar `PaginationUtils` e imports.
- Unificar `getBookings`/`getAllBookings`.
- Eliminar o usar `getBookingsByUserId`.
- Configurar un linter (Checkstyle/SpotBugs/IDE) para imports.

**Dependencias:** ninguna.

**Verificación:** compilación y grep sin referencias.

---

### M-12 · P3 · `Format` de dominio en DTO de respuesta

**Evidencia**

- `src/main/java/com/jg/sistema/show_time/infrastructure/controller/dto/ShowTimeResponseDto.java:13` usa `com.jg.sistema.cinema.domain.model.Format`.
- El DTO de sala usa `Set<String>` para formatos (`CinemaRoomResponseDto.java:10`).

**Impacto**

- El contrato HTTP queda acoplado al modelo de dominio.
- Cambios internos en `Format` pueden romper la API.

**Recomendación**

- Usar un `FormatResponseDto` o un `record` con `id/name/price`.
- Mapear explícitamente en `ShowTimeMapper`.

**Dependencias:** M-08.

**Verificación:** OpenAPI estable ante cambios de dominio.

[Continúa en la siguiente parte]

## Informe auditoría parte 6/9

[Informe de auditoría — parte 6/9]

### M-13 · P3 · Moneda `PEN` hardcodeada

**Evidencia**

- `src/main/java/com/jg/sistema/booking/infrastructure/persistence/mapper/BookingMapper.java:88` devuelve `"PEN"`.
- `src/main/java/com/jg/sistema/payments/infrastructure/StripeGateway.java:39` usa `setCurrency("pen")`.
- `src/main/java/com/jg/sistema/payments/application/PaymentService.java:131` valida `"pen".equalsIgnoreCase(...)`.
- No hay propiedad `app.currency` ni columna de moneda.

**Impacto**

- Imposible operar en otra moneda sin cambios de código.
- La validación de Stripe y la respuesta están acopladas.

**Recomendación**

- Configurar `app.currency` (ISO 4217) y persistir la moneda de la reserva.
- Validar contra la configuración y documentar la limitación de Stripe Perú.

**Dependencias:** migración y Stripe; coordinar con D-14.

**Verificación:** test con moneda configurada distinta de PEN.

---

### M-14 · P3 · CI sin cobertura, análisis estático ni escaneo de dependencias

**Evidencia**

- `.github/workflows/ci.yml:18-19` solo ejecuta `bash mvnw -B clean verify`.
- No hay JaCoCo, SpotBugs, Checkstyle, PMD, OWASP Dependency-Check ni PIT en `pom.xml` (búsqueda sin resultados).
- No se inspecciona `Skipped` en Surefire.
- No hay análisis de seguridad de dependencias.

**Impacto**

- Regresiones de cobertura y calidad pasan desapercibidas.
- Vulnerabilidades de dependencias no se detectan.
- La suite omitida puede dar falsa confianza.

**Recomendación**

- Añadir JaCoCo con umbral mínimo (por ejemplo, 70% líneas en paquetes críticos).
- Añadir SpotBugs/Checkstyle y OWASP Dependency-Check.
- Fallar si `Skipped > 0` en el job de integración.
- Publicar reportes como artefactos.

**Dependencias:** D-15.

**Verificación:** pipeline con un PR de prueba que baje cobertura o introduzca un bug.

---

### M-15 · P3 · Faltan pruebas de contrato, validación, arquitectura y paridad

**Evidencia**

- Solo hay 5 clases de prueba; no hay paquete `contract`, `architecture` ni `validation`.
- `BookingPaymentTests` cubre comportamiento, pero no los contratos OpenAPI.
- No hay pruebas de `ChangeUserPasswordDto`, `ApiEmailDoc`, `ApiBookingDoc`, `ApiUserDoc`, `ApiCinemaRoomDoc`, `ApiAuthDoc`.
- No hay prueba de paridad `test-schema.sql` vs Flyway.

**Impacto**

- Los defectos D-04, D-05, D-08, D-09, D-14 no se detectan automáticamente.
- La deuda de contratos crece sin señal.

**Recomendación**

- Añadir pruebas de contrato con `springdoc`/JSON Schema.
- Añadir pruebas de validación con `@WebMvcTest` o MockMvc.
- Añadir ArchUnit para dependencias entre capas.
- Añadir prueba de paridad de esquema.

**Dependencias:** D-04/D-05/D-08/D-09/D-14.

**Verificación:** las pruebas nuevas fallan con el código actual y pasan tras las correcciones.

---

### M-16 · P3 · Documentación incompleta o desactualizada

**Evidencia**

- `README.md` es detallado en perfiles, auth, reservas, pagos, migraciones y pruebas, pero:
  - no documenta el borrado de salas ni la restricción por asientos/funciones (D-10);
  - no documenta que `/api/formats/**` requiere autenticación (D-12);
  - no documenta que `languages` siempre está vacío (D-17);
  - no documenta Cloudinary ni el ciclo de vida de pósters (D-18/M-06);
  - afirma 8–72 caracteres en cambio de contraseña (D-01);
  - afirma “sin perfil” pero el cambio local activa `dev` (D-02).
- `ApiMovieDoc.java:52-53` dice filesystem, no Cloudinary.

**Impacto**

- Operadores y desarrolladores toman decisiones con información incorrecta.
- Aumenta el costo de onboarding y soporte.

**Recomendación**

- Actualizar README con una sección de “limitaciones conocidas” y “configuración de assets”.
- Documentar códigos de error y esquema `ErrorResponse`.
- Añadir diagrama de arquitectura y flujo de reserva/pago.
- Mantener OpenAPI como fuente de verdad y validarlo en CI.

**Dependencias:** D-01/D-02/D-10/D-12/D-17/D-18.

**Verificación:** revisión de README contra OpenAPI y comportamiento.

---

### M-17 · P3 · Convención TODO/FIXME inexistente y código comentado

**Evidencia**

- Búsqueda de `TODO|FIXME|XXX|HACK` en `src`: **0 coincidencias**.
- `GlobalExceptionHandler.java:122-130` tiene un handler de `InvalidTokenException` comentado.
- No hay `CONTRIBUTING.md` ni sección de convenciones en README.

**Impacto**

- La ausencia de marcadores no significa ausencia de deuda; la deuda queda invisible.
- El código comentado puede quedar obsoleto y confundir.

**Recomendación**

- Adoptar `TODO(owner, fecha): descripción` y `FIXME(issue): ...`.
- Convertir código comentado en issue o eliminarlo.
- Añadir una convención en README/CONTRIBUTING y una revisión en PR.

**Dependencias:** ninguna.

**Verificación:** grep de convención en PRs.

---

### M-18 · P3 · `handleAllExceptions` mal nombrado y handler comentado

**Evidencia**

- `GlobalExceptionHandler.java:48-56`: `@ExceptionHandler(DataIntegrityViolationException.class)` con método `handleAllExceptions`.
- `:122-130`: handler de `InvalidTokenException` comentado.

**Impacto**

- El nombre sugiere que captura todas las excepciones, pero solo maneja integridad de datos.
- El handler comentado deja un caso sin cobertura explícita.

**Recomendación**

- Renombrar a `handleDataIntegrityViolation`.
- Eliminar el bloque comentado o implementarlo con una excepción existente.
- Revisar que no haya `Exception.class` genérico mal ubicado.

**Dependencias:** D-06/D-07.

**Verificación:** revisión de nombres y cobertura de handlers.

---

### M-19 · P3 · Diff local mezcla cosmética y funcionalidad

**Evidencia**

- `pom.xml`: 39 líneas, solo formato de dependencias.
- `MovieService.java`: 3 líneas, limpieza de imports.
- `ShowTimeEntity.java`: 3 líneas, limpieza de imports.
- `application.yaml`: 4 líneas, **dos cambios funcionales** (perfil `dev` por defecto y scope de Facebook).
- `git status --short` muestra `M` en esos 4 archivos y `?? plan/`.

**Impacto**

- Un commit conjunto oculta los cambios de riesgo entre ruido cosmético.
- Dificulta revertir solo el perfil o solo Facebook.
- La revisión de Codex se vuelve más costosa.

**Recomendación**

- Separar commits: cosmética, configuración de perfil, OAuth.
- Aceptar o revertir explícitamente `application.yaml` antes de mergear.
- Añadir `.gitignore` para artefactos locales si `plan/` no debe versionarse.

**Dependencias:** D-02/D-03.

**Verificación:** `git diff` por commit y revisión de intención.

---

## 6. Cobertura cualitativa

| Área | Cobertura | Evidencia | Brechas principales |
|---|---|---|---|
| Autenticación login/refresh/logout | Alta | `BookingPaymentTests` incluye `rotatedRefreshCannotBeReused`, `jwtRejectsDisabledAccountAndRetiredPermissions` | Rate limit en logins exitosos (D-13), contrato refresh (D-09), cambio de contraseña (D-01) |
| Registro/OTP/email | Media | `EmailService`, `AuthRateLimiter`, pruebas de OTP en la suite | OTP en texto plano (M-09), contrato email (D-04), outbox |
| Películas/catálogo | Media | `httpCatalogUsesPaginationAndRoomRenameRejectsIgnoredFields` | Multipart/Cloudinary (M-06/D-18), validación de DTOs, rutas no REST (M-07) |
| Cines/salas/asientos | Media | Prueba de rename de sala | Borrado de sala (D-10), `languages` (D-17), formatos públicos (D-12) |
| Funciones | Media | Pruebas de solapamiento | Actualización con reservas (D-11), contrato (M-08), EAGER (M-03) |
| Reservas | Alta | Concurrencia, expiración, precio servidor, ownership | Confirm/cancel contract (D-05), error schema (D-06/D-07) |
| Pagos/Stripe | Alta | Webhook idempotente, importes, reembolsos, firma | Moneda configurable (M-13), rutas de fallo, Stripe live |
| Seguridad JWT | Alta | Revocación, permisos retirados, 401 | Entry point schema (D-06), filtro triple parse (M-02) |
| Persistencia/migraciones | Media | Flyway V1/V1001, suite PostgreSQL | `test-schema` drift (D-14), skip sin Docker (D-15), índices duplicados (M-10) |
| Contratos/OpenAPI | Baja | 9 interfaces, pero múltiples desalineaciones | D-04/D-05/D-08/D-09, M-08 |
| CI/calidad | Baja | `ci.yml` solo `mvn verify` | M-14, D-15 |
| Documentación | Media | README extenso | D-01/D-02/D-10/D-12/D-17/D-18, M-16 |

### 6.1 Pruebas de comportamiento destacadas

La suite existente demuestra que el equipo priorizó los flujos críticos:

- `checkoutCannotExtendHoldPastShowtime`
- `timeoutRetriesUseSameAttemptAndExpiry`
- `otherUserCannotReadOrCancelReservation`
- `rotatedRefreshCannotBeReused`
- `repeatedWebhookConfirmsOnceAndChecksAmount`
- `reservationIsPendingAndPricedOnServer`
- `jwtRejectsDisabledAccountAndRetiredPermissions`
- `expiredReservationWithoutCheckoutReleasesSeats`
- `persistedCoordinatesAndCapacityMatchRequest`
- `httpCatalogUsesPaginationAndRoomRenameRejectsIgnoredFields`

Estas pruebas son un activo real y deben conservarse; las correcciones propuestas no deberían debilitarlas.

### 6.2 Vacíos de cobertura que más riesgo aportan

1. **Contratos**: no se valida que OpenAPI coincida con los controladores.
2. **Validación**: no se prueban límites de DTOs (contraseña, asientos, campos desconocidos).
3. **Errores**: no se prueba el cuerpo de 400/401/403/409/429.
4. **Migraciones**: H2 no usa Flyway y PostgreSQL se omite.
5. **Operaciones destructivas**: borrado de sala, actualización de función con reservas.
6. **Configuración**: perfil por defecto y OAuth providers.

[Continúa en la siguiente parte]

## Informe auditoría parte 7/9

[Informe de auditoría — parte 7/9]

## 7. Auditoría de contratos Swagger/OpenAPI

### 7.1 Matriz de desalineaciones

| Endpoint | Contrato | Comportamiento real | Hallazgo |
|---|---|---|---|
| `POST /api/email/verify-email` | `email`/`code` como `PATH` (`ApiEmailDoc.java:18`) | `@RequestParam` (`EmailController.java:24`) | D-04 |
| `POST /api/email/resend-code` | `email` como `PATH` (`ApiEmailDoc.java:30`) | `@RequestParam` (`EmailController.java:31`) | D-04 |
| `PUT /api/bookings/{id}/confirm` | “mark payment as complete”, solo 200/404 (`ApiBookingDoc.java:110-118`) | Reconciliación Stripe; 409 si no está pagada (`PaymentService.java:90-96`) | D-05 |
| `PUT /api/bookings/{id}/cancel` | 400 “already cancelled” (`ApiBookingDoc.java:96-108`) | 200 idempotente; 409 para usada/iniciada/estado inválido (`PaymentService.java:98-111`) | D-05 |
| `POST /api/auth/refreshToken` | 400 expirado (`ApiAuthDoc.java:49-51`) | 401 expirado (`RefreshTokenService.java:58-62`, `GlobalExceptionHandler.java:278-286`) | D-09 |
| `GET /api/user` | 200 `ApiResponseDTO` (`ApiUserDoc.java:24-26`) | `List<UserResponseDTO>` (`UserController.java:37-42`) | D-08 |
| `GET /api/user/{id}` | 200 `ApiResponseDTO` (`ApiUserDoc.java:38-40`); 400 not found | `UserResponseDTO`; 404 (`GlobalExceptionHandler.java:72-79`) | D-08 |
| `GET /api/cinema-rooms` | 200 `ApiResponseDTO` (`ApiCinemaRoomDoc.java:24-26`); “admin” | `List<CinemaRoomResponseDto>`; público (`SecurityConfig.java:51`) | D-08 |
| `GET /api/cinema-rooms/{id}` | 200 `ApiResponseDTO`; “admin” (`ApiCinemaRoomDoc.java:33-42`) | `CinemaRoomResponseDto`; público | D-08 |
| `GET /api/cinemas/filtered` | 200 sin schema (`ApiCinemaDoc.java:31-35`) | `PagedModel<CinemaResponseDto>` | M-08 |
| `POST /api/auth/login` | 200/401 (`ApiAuthDoc.java:19-28`) | También 429 por rate limit | D-13/M-08 |
| `GET /api/formats` | Catálogo público sin `@SecurityRequirement` | Requiere auth por `SecurityConfig` | D-12 |
| `GET /api/show-times/**` | Sin contrato dedicado | Público (`SecurityConfig.java:47`) | M-08 |
| `POST /api/payments/**` | `@Operation` inline | Sin contrato completo | M-08 |
| `POST /api/movies/create` | “file system” (`ApiMovieDoc.java:52-53`) | Cloudinary (`MovieService.java:105-114`) | D-18 |

### 7.2 Observaciones transversales

- Los contratos usan `ErrorResponse` para la mayoría de errores, pero el 401 del entry point no lo cumple (D-06).
- Varios contratos documentan `401` en endpoints públicos (por ejemplo, `ApiCinemaRoomDoc`), lo que confunde.
- No hay `@SecurityRequirement` uniforme: `ApiUserDoc` y `ApiCinemaRoomDoc` lo tienen a nivel de interfaz; `ApiFormatDoc` no.
- No hay ejemplos de request/response ni `servers`; OpenAPI es funcional pero mínimo.
- No hay pruebas de contrato que detecten estas desalineaciones.

---

## 8. Validaciones de DTOs

### 8.1 Matriz de validación

| DTO | Validaciones actuales | Brecha |
|---|---|---|
| `ChangeUserPasswordDto` | `@NotBlank` en los 3 campos (`:5-9`) | Sin `@Size(8,72)`; D-01 |
| `UserRequestDTO` | `@NotBlank`, `@Email`, `@Size(8,72)` (`:9-15`) | Correcto |
| `UserAdminRequestDTO` | `@NotBlank`, `@Email`, `@Size(8,72)`, `@NotEmpty roles` (`:10-14`) | Correcto; roles no valida existencia en DTO (servicio lo hace) |
| `AuthRequestDTO` | `@NotBlank`, `@Email` (`:5-10`) | Correcto; no limita longitud de password (login no debe) |
| `MovieRequestDto` | `@NotBlank`, `@Positive duration` (`:9-13`) | No valida rango de duración, clasificación, género |
| `CinemaRequestDto` | `@NotBlank`, `@PositiveOrZero roomQuantity` (`:10-30`) | No valida latitud/longitud, tamaños |
| `CinemaRoomRequestDto` | `@NotNull cinemaId`, `@NotBlank name`, `@NotEmpty seats`, `@Valid` (`:12-19`) | No valida capacidad vs asientos |
| `SeatRequestDto` | `@NotBlank row`, `@NotNull number/posX/posY` (`:7-13`) | No valida rangos positivos |
| `ShowTimeRequestDto` | `@NotNull movieId/cinemaRoomId/formatId/startTime` (`:9-12`) | No valida start futuro en DTO (servicio lo hace) |
| `BookingRequestDto` | `@NotNull showTimeId`, `@NotEmpty`, `@Size(max=10)` (`:10-14`) | Correcto; no valida UUIDs existentes (servicio lo hace) |
| `FormatRequestDto` | `@NotBlank name`, `@NotNull price` (`:10-13`) | No valida `price > 0` en DTO; la entidad/migración sí |

### 8.2 Observaciones

- El proyecto usa `@Valid` en la mayoría de controladores; el flujo de validación está bien encaminado.
- La brecha más importante es `ChangeUserPasswordDto` porque contradice una regla de seguridad documentada.
- Las validaciones de rango (duración, precio, coordenadas, capacidad) dependen del servicio o de constraints de BD; conviene añadirlas en DTO para errores 400 claros.
- `fail-on-unknown-properties: true` es una buena decisión, pero requiere el handler de D-07 para devolver un cuerpo consistente.

---

## 9. Duplicaciones y código muerto

| Elemento | Evidencia | Impacto | Recomendación |
|---|---|---|---|
| `test-schema.sql` vs Flyway | `src/test/resources/test-schema.sql` vs `db/migration/V1__cinema_schema.sql` | Deriva de esquema (D-14) | Generar desde Flyway o prueba de paridad |
| `PaginationUtils` | Sin usos; imports en `BookingController.java:13`, `MovieController.java:14` | Código muerto | Eliminar |
| `BookingService.getBookings()` | `:154-156`, duplica `getAllBookings()` `:148-150` | Duplicación | Unificar |
| `BookingService.getBookingsByUserId()` | `:188-193`, sin usos | Código muerto | Eliminar o usar |
| `AuthResponseDto` import | `AuthenticationService.java:11` | Import sin uso | Eliminar |
| Índices `legacy_*` | `V1001:68-72` vs `V1:9-10,22` | Índices duplicados (M-10) | Eliminar/condicionar |
| Estados de pago como strings | `PaymentService.java:53-54,76-77,84-85,101-106,122-150` | Mágicos y repetidos | Enum/constantes |
| `creatAt` | Dominio, entidad, DTO, columna | Typo repetido (D-16) | Renombrar con alias |
| `handleAllExceptions` | `GlobalExceptionHandler.java:48-56` | Nombre engañoso | Renombrar |
| Handler `InvalidTokenException` comentado | `GlobalExceptionHandler.java:122-130` | Código muerto | Implementar o eliminar |

### 9.1 Falsos positivos descartados

- **Cache Redis:** no se reporta inconsistencia de cache. `CacheConfig.java:48` configura `transactionAware()`, por lo que las escrituras se cachean después del commit; no hay evidencia de un defecto en ese punto.
- **Import `AuthResponseDto` en `AuthenticationService`:** es un import sin uso (`AuthenticationService.java:11`), no un defecto funcional. Se incluye solo como limpieza en M-11.
- **`CinemaRoomRequestDto` con `@Valid`:** la anotación sí se aplica; el defecto real es la ausencia de `@NotNull` en el elemento de la lista (D-20), no la falta de `@Valid`.
- **Suite PostgreSQL:** el skip local no implica que el código de producción falle; es un problema de infraestructura de pruebas y CI (D-15), no un defecto funcional del endpoint.

---

## 10. TODO/FIXME y convenciones

- **Resultado:** 0 coincidencias de `TODO`, `FIXME`, `XXX` o `HACK` en `src`.
- **Interpretación:** no hay marcadores de deuda, pero sí deuda no trackeada (contratos, validaciones, migraciones, CI). La ausencia de marcadores no es una virtud por sí misma.
- **Código comentado:** `GlobalExceptionHandler.java:122-130` conserva un handler completo comentado; debería convertirse en issue o eliminarse.
- **Convención recomendada:** `TODO(owner, YYYY-MM-DD): descripción` y `FIXME(issue): ...`; incluir en README/CONTRIBUTING y revisar en PR.
- **CI recomendada:** un check simple que advierta si se añaden `TODO` sin issue, o que prohíba `FIXME` en ramas de release.

---

## 11. Documentación

### 11.1 Fortalezas

`README.md` es notablemente completo para un proyecto académico:

- Describe perfiles (`dev`, `test`, `prod`), migraciones y datos de demo (`:24-51`).
- Explica autenticación, OTP, rate limits y OAuth (`:53-70`).
- Documenta reservas, pagos Stripe, expiración, reconciliación y reembolsos (`:72-135`).
- Documenta cambios de contrato (`:137-145`).
- Describe pruebas y CI (`:147-159`).
- Advierte sobre secretos y `target/` (`:161-164`).

### 11.2 Inexactitudes y brechas

| Tema | Evidencia | Problema |
|---|---|---|
| Contraseñas 8–72 | `README.md:56` | El cambio de contraseña no lo cumple (D-01) |
| “Sin perfil y en prod” | `README.md:26-30` | El cambio local activa `dev` por defecto (D-02) |
| Póster en filesystem | `ApiMovieDoc.java:52-53` | Se usa Cloudinary (D-18) |
| Borrado de salas | No documentado | Falla con asientos (D-10) |
| Formatos públicos | No documentado | `/api/formats/**` requiere auth (D-12) |
| `languages` | No documentado | Siempre vacío (D-17) |
| Suite PostgreSQL | `README.md:157-159` | Se omite sin Docker; CI no lo detecta (D-15) |
| Esquema de errores | No documentado | 401/403 inconsistentes (D-06) |
| Cloudinary lifecycle | No documentado | Sin borrado/limpieza (M-06) |

### 11.3 Recomendaciones documentales

- Añadir una sección “Limitaciones conocidas” con D-10, D-12, D-17 y D-18.
- Documentar el esquema `ErrorResponse` y los códigos por endpoint.
- Añadir un diagrama de arquitectura (capas/hexagonal) y del flujo reserva → checkout → webhook → confirmación.
- Documentar variables de entorno de Cloudinary, Stripe, OAuth y perfiles.
- Mantener OpenAPI como fuente de verdad y validarlo en CI.

---

## 12. Cambios locales sin commit

### 12.1 Inventario

| Archivo | Cambio | Tipo | Riesgo |
|---|---|---|---|
| `pom.xml` | 39 líneas, formato de dependencias | Cosmético | Bajo |
| `src/main/java/.../MovieService.java` | 3 líneas, limpieza de imports | Cosmético | Bajo |
| `src/main/java/.../ShowTimeEntity.java` | 3 líneas, limpieza de imports | Cosmético | Bajo |
| `src/main/resources/application.yaml` | Perfil `dev` por defecto + eliminación de scope Facebook | **Funcional** | **Alto** (D-02/D-03) |
| `plan/` | Directorio no rastreado | Artefacto local | Bajo; no tocar sin confirmar |

### 12.2 Evaluación

- Los cambios en `pom.xml`, `MovieService.java` y `ShowTimeEntity.java` no alteran comportamiento; son seguros de commitear por separado.
- `application.yaml` contiene dos decisiones de producto:
  1. **Perfil `dev` por defecto:** facilita el arranque local, pero contradice README y riesgo de demo data en despliegues.
  2. **Scope de Facebook eliminado:** puede ser intencional (evitar permisos), pero rompe el flujo que exige email.
- **Decisión requerida antes de mergear:** aceptar y documentar, o revertir. No dejar el diff mixto.
- `git status` muestra `?? plan/`; si es un artefacto de auditoría, añadirlo a `.gitignore` o eliminarlo con confirmación del owner. No se tocó.

### 12.3 Recomendación de commits

1. `chore: format pom and clean imports` (cosmético).
2. `feat(config): activate dev profile explicitly` (si se acepta; documentar).
3. `fix(oauth): restore Facebook email scope` (si se acepta; probar).
4. `docs: update profile and OAuth setup` (README).

[Continúa en la siguiente parte]

## Informe auditoría parte 8/9

[Informe de auditoría — parte 8/9]

## 13. Plan de revisión para Codex

> Este plan asume que Codex ejecutará Maven y Docker; el auditor no los ejecutó.

### Fase 0 — Preflight (30 min)

**Objetivo:** congelar la base y evitar mezclar cambios.

- [ ] `git rev-parse HEAD` → confirmar `42a83c0`.
- [ ] `git status --short` y `git diff` → revisar los 4 archivos modificados.
- [ ] Decidir `application.yaml`: revertir o aceptar con justificación.
- [ ] Confirmar Docker disponible: `docker info`.
- [ ] Ejecutar baseline: `./mvnw -B clean verify`.
- [ ] Guardar OpenAPI: levantar con perfil de test o `springdoc.api-docs.enabled=true`; `curl http://localhost:8080/v3/api-docs > openapi-before.json`.
- [ ] Revisar que no se lean `.env` reales en pruebas.

**Salida:** árbol limpio o diff documentado; baseline verde; OpenAPI antes.

### Fase 1 — P1 (0.5–1 día)

- [ ] **D-01:** añadir `@Size(min=8,max=72)` en `ChangeUserPasswordDto`; guard en servicio; prueba de límites.
- [ ] **D-02:** eliminar default `dev` o hacerlo explícito por variable; prueba sin perfil; actualizar README.
- [ ] **D-03:** restaurar scope Facebook o documentar/validar; prueba OAuth mock.

**Criterio de aceptación:** 3 pruebas nuevas verdes; sin datos demo en contexto sin perfil; Facebook config probada.

### Fase 2 — Contratos y errores (1–1.5 días)

Orden recomendado:

1. **D-06:** unificar 401/403 con `ErrorResponse`.
2. **D-07:** handlers de JSON/multipart/constraint.
3. **D-04:** email query params.
4. **D-05:** confirm/cancel contract.
5. **D-08:** User/CinemaRoom schemas y acceso.
6. **D-09:** refresh 401.

- [ ] Añadir pruebas de contrato (`/v3/api-docs`) y de cuerpo de error.
- [ ] Comparar `openapi-before.json` vs `openapi-after.json`; documentar cambios.

**Criterio de aceptación:** OpenAPI coincide con controladores; 401/403 mismo esquema; JSON inválido devuelve 400 `ErrorResponse`.

### Fase 3 — Funcional P2 (1 día)

- [ ] **D-10:** decidir bloquear vs cascada; implementar; prueba con asientos/funciones.
- [ ] **D-11:** excepción específica y título 409 correcto; prueba.
- [ ] **D-12:** permitir GET de formatos o documentar auth; prueba.
- [ ] **D-13:** separar check/recordFailure; prueba 11 logins exitosos/fallidos.
- [ ] **D-19:** añadir backoff/`next_attempt_at` y prueba de 101 pendientes.
- [ ] **D-20:** añadir `@NotNull` al elemento de `seats` y prueba HTTP 400.

**Criterio de aceptación:** endpoints destructivos con comportamiento definido; rate limit no bloquea uso legítimo.

### Fase 4 — Infraestructura de pruebas (0.5–1 día)

- [ ] **D-14:** Flyway en H2 o prueba de paridad; duplicados de título/nombre.
- [ ] **D-15:** job CI PostgreSQL con Docker; fallar si `Skipped > 0`.
- [ ] Publicar reportes y resumen de pruebas.

**Criterio de aceptación:** suite PostgreSQL ejecutada en CI; H2 alineado; reporte con 0 skipped en integración.

### Fase 5 — P3/mejoras (1–2 días)

Agrupar por área para evitar conflictos:

- **Persistencia/rendimiento:** M-01, M-02, M-03, M-05, M-10.
- **API/docs:** M-07, M-08, M-12, M-13, M-16.
- **Seguridad:** M-04, M-09.
- **Limpieza:** M-11, M-17, M-18.
- **Proceso:** M-19.

**Criterio de aceptación:** sin cambios de comportamiento no intencionales; tests verdes; cobertura/estática si se añade.

### Fase 6 — Cierre

- [ ] `./mvnw -B clean verify` completo.
- [ ] Suite PostgreSQL con Docker.
- [ ] `git diff` final revisado.
- [ ] OpenAPI final comparado.
- [ ] Smoke test manual: login, registro, catálogo, reserva, checkout (stub), webhook, cancelación.
- [ ] README actualizado.
- [ ] Sin secretos en el diff.

### 13.1 Dependencias entre hallazgos

```text
D-06 (error schema)
  ├── D-07 (handlers)
  ├── D-04 (email contract)
  ├── D-05 (booking contract)
  ├── D-08 (user/room schemas)
  └── D-09 (refresh contract)

D-14 (schema parity) ── D-15 (Postgres/CI)
D-10 (delete room) ── decisión de producto ── posible migración
D-13 (rate limit) ── diseño atómico
D-19 (reconciler) ── migración de backoff ── M-01
D-20 (null seat) ── D-07 (error body)
D-02/D-03 (config local) ── decisión de aceptar/revertir
M-01 (SQL layers) ── después de D-10/D-13
M-10 (indexes) ── D-14
M-16 (docs) ── D-01/D-02/D-10/D-12/D-17/D-18
```

### 13.2 Riesgos del plan

| Riesgo | Mitigación |
|---|---|
| Cambiar `creatAt` rompe clientes | Alias/periodo de transición; no hacerlo en el mismo release que otros cambios de contrato |
| Eliminar default `dev` rompe onboarding | Documentar `SPRING_PROFILES_ACTIVE=dev` y script de arranque |
| Facebook scope requiere revisión de app | Probar con app de desarrollo; documentar |
| Borrado de sala en cascada pierde historial | Preferir bloquear con 409; si se cascada, solo sin funciones/reservas |
| Unificar errores rompe clientes | Versionar o documentar; mantener campos compatibles |
| Testcontainers no corre en CI | Job dedicado con Docker y check de skipped |
| Migración de OTP a hash | Migración Flyway + compatibilidad temporal |

### 13.3 Checklist de revisión para Codex

- [ ] ¿El diff incluye solo cambios intencionales?
- [ ] ¿`application.yaml` fue aceptado/revertido explícitamente?
- [ ] ¿Los P1 tienen pruebas de límites/fracaso?
- [ ] ¿401 y 403 devuelven el mismo esquema?
- [ ] ¿JSON inválido devuelve 400 `ErrorResponse`?
- [ ] ¿OpenAPI no tiene parámetros PATH falsos?
- [ ] ¿Confirm/cancel documentan 409/200 correctamente?
- [ ] ¿Refresh expirado devuelve 401?
- [ ] ¿Borrar sala tiene comportamiento definido y probado?
- [ ] ¿Formatos públicos funcionan sin token?
- [ ] ¿11 logins exitosos no producen 429?
- [ ] ¿La suite PostgreSQL corre y no se omite?
- [ ] ¿`test-schema.sql` coincide con Flyway?
- [ ] ¿No hay secretos ni `.env` en el diff?
- [ ] ¿README refleja el comportamiento real?

---

## 14. Pruebas prioritarias

| # | Prueba | Tipo | Escenario | Resultado esperado | Hallazgo |
|---|---|---|---|---|---|
| 1 | `changePasswordRejectsTooShortAndTooLong` | MockMvc | 7/8/72/73 caracteres | 400 en 7/73; 200 en 8/72 | D-01 |
| 2 | `defaultProfileDoesNotLoadDemoCatalog` | Contexto | Arranque sin perfil | Sin usuarios demo; perfil no `dev` | D-02 |
| 3 | `facebookLoginRequiresEmailScope` | OAuth mock | Email nulo/presente | 400 controlado / éxito | D-03 |
| 4 | `verifyEmailUsesQueryParameters` | Contrato | `/v3/api-docs` | Sin path params; query params | D-04 |
| 5 | `confirmUnpaidBookingReturns409` | MockMvc | Reserva no pagada | 409 `ErrorResponse` | D-05 |
| 6 | `cancelAlreadyCancelledIsIdempotent` | MockMvc | Reserva cancelada | 200, sin 400 | D-05 |
| 7 | `unauthenticatedAndForbiddenUseErrorResponseSchema` | MockMvc | Sin token / sin rol | 401/403 con `error,message,status` | D-06 |
| 8 | `malformedJsonReturns400ErrorResponse` | MockMvc | Propiedad desconocida | 400 `ErrorResponse` | D-07 |
| 9 | `userAndRoom200SchemasMatchControllers` | Contrato | `/v3/api-docs` | Schemas correctos | D-08 |
| 10 | `refreshExpiredReturns401` | MockMvc | Refresh expirado | 401 | D-09 |
| 11 | `deleteRoomWithSeatsReturns409OrCascades` | Integración | Sala con asientos | 409 claro o cascada segura | D-10 |
| 12 | `updateShowtimeWithActiveBookingReturnsSpecificConflict` | Integración | Función con reserva | 409 título específico | D-11 |
| 13 | `formatsArePublicForCatalog` | MockMvc | GET sin token | 200 | D-12 |
| 14 | `successfulLoginsDoNotConsumeRateLimit` | Integración | 11 logins correctos | 200, no 429 | D-13 |
| 15 | `testSchemaMatchesFlyway` | Integración | Metadatos H2/Flyway | Sin diferencias | D-14 |
| 16 | `postgresSuiteIsNotSkippedInCi` | CI | Surefire | `Skipped == 0` | D-15 |
| 17 | `bookingResponseExposesCreatedAtAlias` | Contrato | JSON reserva | `createdAt`/alias | D-16 |
| 18 | `roomResponseLanguagesIsPopulatedOrAbsent` | Contrato | JSON sala | Dato real o campo ausente | D-17 |
| 19 | `openApiMovieDescriptionMentionsCloudinary` | Contrato | `/v3/api-docs` | “Cloudinary” | D-18 |
| 20 | `paymentCurrencyIsConfigurable` | Integración | Moneda distinta de PEN | Stripe y respuesta coherentes | M-13 |
| 21 | `jwtFilterParsesTokenOnce` | Unitario | Token válido | 1 parseo, 1 consulta | M-02 |
| 22 | `userEntityToStringDoesNotExposePassword` | Unitario | `toString()` | Sin password | M-04 |
| 23 | `reconcilerDoesNotStarveBeyondFirst100` | Integración | 101 pendientes; 100 fallan | La #101 se procesa | D-19 |
| 24 | `nullSeatElementReturns400` | MockMvc | `seats:[null]` | 400 `ErrorResponse` | D-20 |

**Orden de ejecución sugerido:** 1–3 (P1), 4–10 (contratos/errores), 11–14 (funcional), 15–16 (infra), 17–22 (calidad).

[Continúa en la siguiente parte]

## Informe auditoría parte 9/9

[Informe de auditoría — parte 9/9]

## 15. Anexos

### A. Índice de evidencia principal

| Archivo | Líneas | Uso |
|---|---|---|
| `ChangeUserPasswordDto.java` | 5-9 | D-01 |
| `UserService.java` | 129-149 | D-01 |
| `README.md` | 56 | D-01 |
| `application.yaml` | 62-64 | D-02 |
| `V1000__demo_catalog.sql` | 8,10 | D-02 |
| `Oauth2SuccessHandler.java` | 26 | D-03 |
| `OAuthAccountService.java` | 26 | D-03 |
| `ApiEmailDoc.java` | 18,30 | D-04 |
| `EmailController.java` | 24,31 | D-04 |
| `ApiBookingDoc.java` | 96-118 | D-05 |
| `PaymentService.java` | 90-111 | D-05 |
| `JwtAuthenticationEntryPoint.java` | 19-25 | D-06 |
| `ErrorResponse.java` | 3 | D-06 |
| `GlobalExceptionHandler.java` | 132-140 | D-06 |
| `application.yaml` | 6-8 | D-07 |
| `GlobalExceptionHandler.java` | 39-336 | D-07 |
| `ApiUserDoc.java` | 24-41 | D-08 |
| `UserController.java` | 37-49 | D-08 |
| `ApiCinemaRoomDoc.java` | 22-42 | D-08 |
| `CinemaRoomController.java` | 33-43 | D-08 |
| `SecurityConfig.java` | 36-53 | D-08/D-12 |
| `ApiAuthDoc.java` | 49-54 | D-09 |
| `RefreshTokenService.java` | 58-62 | D-09 |
| `GlobalExceptionHandler.java` | 278-286 | D-09 |
| `CinemaRoomService.java` | 91-96 | D-10 |
| `V1__cinema_schema.sql` | 9-10 | D-10 |
| `ShowTimeService.java` | 93 | D-11 |
| `GlobalExceptionHandler.java` | 251-275 | D-11 |
| `FormatController.java` | 22,28,36 | D-12 |
| `AuthenticationService.java` | 37 | D-13 |
| `AuthRateLimiter.java` | 25-37 | D-13 |
| `test-schema.sql` | 6,10 | D-14 |
| `PostgresBookingTests.java` | 10 | D-15 |
| `ci.yml` | 18-19 | D-15/M-14 |
| `BookingResponseDto.java` | 20 | D-16 |
| `CinemaRoomMapper.java` | 51 | D-17 |
| `ApiMovieDoc.java` | 52-53 | D-18 |
| `MovieService.java` | 105-114 | D-18/M-06 |
| `CloudinaryAdapter.java` | 18-22 | D-18/M-06 |
| `PaymentService.java` | 186-195 | D-19 |
| `CinemaRoomRequestDto.java` | 18-19 | D-20 |
| `CinemaRoomMapper.java` | 62-68 | D-20 |
| `SeatMapper.java` | 39-46 | D-20 |
| `plan/null-seat-probe.log` | 2-3 | D-20 |

### B. Comandos de solo lectura usados

```text
git status --short
git diff --stat
git diff -- <4 archivos>
Select-String ... target/surefire-reports
grep TODO|FIXME|XXX|HACK src
grep PaginationUtils src
grep @ExceptionHandler GlobalExceptionHandler.java
grep @(NotBlank|NotNull|...) src/**/*Dto.java
```

No se ejecutó `mvn`, `docker`, ni se leyó `.env`.

### C. Inventario resumido

- **Java:** 230 archivos.
- **Controladores:** 13.
- **Contratos Swagger:** 9 (`ApiAuthDoc`, `ApiEmailDoc`, `ApiUserDoc`, `ApiMovieDoc`, `ApiCinemaDoc`, `ApiFormatDoc`, `ApiCinemaRoomDoc`, `ApiSeatDoc`, `ApiBookingDoc`).
- **Pruebas:** 5 clases (`BookingPaymentTests`, `CacheSerializationTests`, `PostgresBookingTests`, `SistemaApplicationTests`, `StripeSignatureTests`).
- **Migraciones:** `V1__cinema_schema.sql`, `V1001__upgrade_baselined_legacy_schema.sql`, `V1000__demo_catalog.sql` (demo).
- **CI:** `.github/workflows/ci.yml`.

### D. Glosario

- **P1/P2/P3:** prioridad alta/media/baja.
- **DTO:** Data Transfer Object.
- **OTP:** One-Time Password.
- **JWT:** JSON Web Token.
- **FK:** Foreign Key.
- **H2:** base de datos en memoria usada en tests.
- **Testcontainers:** contenedores Docker para pruebas de integración.
- **Flyway:** herramienta de migraciones de base de datos.
- **OpenAPI/Swagger:** especificación y UI de contrato HTTP.

### E. Supuestos

- El commit `42a83c0` es la base real del proyecto; los cambios locales son los únicos no versionados.
- `target/surefire-reports` corresponde a una corrida válida del código actual o muy cercano; no se regeneró.
- Docker no está disponible en el entorno del auditor; por eso la suite PostgreSQL no se ejecutó.
- El directorio `plan/` no rastreado no forma parte del alcance funcional y no se modificó.

---

**Fin del informe.**

[FIN DEL INFORME]

## Auditoría completada: 20 defectos, 19 mejoras; informe en 9 partes

Auditoría de solo lectura completada sobre HEAD 42a83c0 más el diff local: 20 defectos (3 P1, 14 P2, 3 P3) y 19 mejoras, todos con archivo:línea, impacto, prioridad, recomendación, dependencias y prueba prioritaria. El informe completo se entregó en 9 partes numeradas por Orca y quedó en C:\Users\marti\.opencode\plan\informe-auditoria-sistema.md, incluyendo el estado real de pruebas (45 descubiertas, 23 OK, 22 PostgreSQL omitidas por Docker), contratos Swagger, validaciones DTO, duplicaciones, TODO/FIXME, documentación, diff local y plan de revisión para Codex. No se modificó ningún archivo del proyecto ni se ejecutó Maven o Docker; los riesgos principales son el perfil dev por defecto, el reconciliador con LIMIT 100 sin backoff y el NPE por seats:[null], listos para revisión.


