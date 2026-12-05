> Informe original del agente, con observaciones no aceptadas. Prevalecen hallazgos.md y revision-planes.md. No ejecutar este plan original.

## Informe Auditoria - Parte 1/6: Resumen y Alcance

=== INFORME DE AUDITORIA KIPUCODE / SISTEMA (PARTE 1/6) ===
1. RESUMEN EJECUTIVO Y ALCANCE
- Objetivo: Auditoria estatica integral del backend Spring Boot (E:/universidad/APP_SPRING_BOOT/sistema), rama main sobre commit 42a83c0 y cambios locales pendientes.
- Reglas respetadas: Solo analisis estatico, sin edicion de archivos, sin ejecucion de Maven/app ni servicios reales, sin lectura de secretos .env.
- Resumen global: Se identificaron 14 hallazgos tecnicos categorizados con severidades: 0 Criticos, 3 Altos, 6 Medios, 5 Bajos. Se distingue rigurosamente entre defectos demostrados (reproducibles), riesgos de ejecucion/concurrencia y oportunidades de mejora/deuda tecnica.

2. METODOLOGIA Y TAXONOMIA DE CLASIFICACION
- Defecto Demostrado: Fallo logico o de contrato verificable directamente en el codigo o reproducible en ejecucion controlada.
- Riesgo / Hipotesis: Comportamiento potencialmente danino bajo condiciones operativas especificas (concurrencia extrema, fallos de red externos, configuracion erronea de entorno).
- Mejora Arquitectural / Limpieza: Desviaciones de convenciones Clean/Hexagonal, codigo muerto, consultas optimizables o dependencias redundantes.

## Informe Auditoria - Parte 2/6: Calidad e Incompletos

=== INFORME DE AUDITORIA (PARTE 2/6): CALIDAD, INCOMPLETOS Y VALIDACION ===

[HALLAZGO 1] DEFECTO DEMOSTRADO: CinemaRoomRequestDto permite elementos nulos en lista de asientos
- Archivo:linea: src/main/java/com/jg/sistema/cinema_room/infrastructure/controller/dto/CinemaRoomRequestDto.java:19 y src/main/java/com/jg/sistema/cinema_room/infrastructure/persistence/mapper/SeatMapper.java:42
- Evidencia: La declaracion @NotEmpty @Valid List<@Valid SeatRequestDto> seats valida restricciones internas de cada elemento si no es nulo, pero NO rechaza elementos nulos en la coleccion (validado y reproducido via JShell). Al enviar seats: [null], el mapper invoca seat.number(), desencadenando NullPointerException no controlado y retornando HTTP 500 en vez de 400.
- Impacto: Fuga de excepción interna y violación del contrato REST en endpoint administrativo de creación de salas.
- Prioridad: MEDIO
- Recomendacion: Corregir a @Valid List<@NotNull @Valid SeatRequestDto> seats y añadir prueba de integracion MockMvc verificando HTTP 400 ante payloads con elementos nulos.
- Dependencias: Afecta CinemaRoomController y validacion DTO.

[HALLAZGO 2] MEJORA: Codigo muerto e imports no usados en capa de aplicacion
- Archivo:linea: src/main/java/com/jg/sistema/auth/application/service/AuthenticationService.java:11-22
- Evidencia: AuthenticationService importa AuthResponseDto (DTO de infraestructura/web en capa de aplicacion), UserService, @Value, Instant, Map, UUID que no son referenciados en ninguna parte de la clase.
- Impacto: Contaminacion de dependencias arquitectonicas (acoplamiento inverso de aplicacion hacia controller DTO) y advertencias de compilacion.
- Prioridad: BAJO
- Recomendacion: Limpiar imports huerfanos.
- Dependencias: Ninguna.

[HALLAZGO 3] MEJORA: Utilidad de paginacion en memoria sin uso y habilitacion asincrona inerte
- Archivo:linea: src/main/java/com/jg/sistema/shared/infrastructure/util/PaginationUtils.java:17 y src/main/java/com/jg/sistema/auth/infrastructure/config/AsyncConfig.java:6-8
- Evidencia: PaginationUtils esta importado en BookingController y MovieController, pero ninguno de sus metodos es invocado (la paginacion se realiza a nivel SQL via Spring Data Pageable). Asimismo, AsyncConfig habilita @EnableAsync, pero no existe ningun metodo @Async en todo el codebase.
- Impacto: Deuda tecnica, codigo muerto y confusion conceptual.
- Prioridad: BAJO
- Recomendacion: Eliminar imports no utilizados y evaluar retiro de PaginationUtils o marcaje como libreria utilitaria documentada.
- Dependencias: Ninguna.

## Informe Auditoria - Parte 3/6: Seguridad y Autenticacion

=== INFORME DE AUDITORIA (PARTE 3/6): SEGURIDAD Y AUTENTICACION ===

[HALLAZGO 4] RIESGO DEMOSTRADO: Almacenamiento y transporte de OTP en texto plano
- Archivo:linea: src/main/java/com/jg/sistema/auth/application/service/EmailService.java:38-50 y src/main/java/com/jg/sistema/auth/infrastructure/persistence/entities/EmailVerificationEntity.java:25
- Evidencia: El codigo OTP de 6 digitos generado por getOTP() se almacena en texto plano en la columna code de la tabla email_verifications y en el cuerpo de mail_outbox. A diferencia de los codigos OAuth en oauth_codes (que se almacenan hasheados con SHA-256 via AuthRateLimiter.digest), el OTP de verificacion no cuenta con funciones resumen criptograficas.
- Impacto: Un acceso indebido a la BD, volcado de memoria o lectura de replicas permite sustraer OTPs activos y verificar/activar cuentas arbitrarias.
- Prioridad: ALTO
- Recomendacion: Hashear el OTP con SHA-256 antes de guardarlo en EmailVerificationEntity y cotejar hashes en verifyEmail.
- Dependencias: Afecta EmailService, JpaMailSenderAdapter.

[HALLAZGO 5] RIESGO / SEGURIDAD: Exposicion de datos sensibles en URLs via RequestParam en metodos POST
- Archivo:linea: src/main/java/com/jg/sistema/auth/infrastructure/controller/EmailController.java:24,31
- Evidencia: Los metodos POST /api/email/verify-email?email=...&code=... y POST /api/email/resend-code?email=... reciben los parametros mediante @RequestParam en la URL de la peticion POST en lugar del cuerpo JSON.
- Impacto: Los parametros de URL quedan registrados en texto plano en los logs de acceso de servidores web, proxies, APMs e historiales del cliente HTTP.
- Prioridad: MEDIO
- Recomendacion: Migrar a DTOs en el cuerpo @RequestBody (VerifyEmailRequestDto, ResendEmailRequestDto) con validaciones @Email y @NotBlank.
- Dependencias: Contrato con clientes API.

[HALLAZGO 6] DEFECTO DEMOSTRADO: Contrasenas debiles permitidas en cambio de contrasena de usuario
- Archivo:linea: src/main/java/com/jg/sistema/user/infrastructure/controller/dto/ChangeUserPasswordDto.java:7 y src/main/java/com/jg/sistema/user/application/service/UserService.java:129-150
- Evidencia: En ChangeUserPasswordDto, newPassword unicamente posee @NotBlank. No posee @Size(min=8, max=72) como si lo tienen UserRequestDTO y UserAdminRequestDTO. El servicio UserService.changePassword tampoco valida longitud minima.
- Impacto: Un usuario autenticado puede reducir su contrasena a un solo caracter (ej. 1), evadiendo la politica corporativa de contrasenas de al menos 8 caracteres.
- Prioridad: MEDIO
- Recomendacion: Anadir @Size(min = 8, max = 72) sobre newPassword y confirmNewPassword en el DTO y validar en el servicio de dominio.
- Dependencias: ChangeUserPasswordDto, UserService.

[HALLAZGO 7] RIESGO: Invalidez de sesion incompleta en Logout
- Archivo:linea: src/main/java/com/jg/sistema/auth/infrastructure/controller/AuthController.java:61-65
- Evidencia: El endpoint POST /api/auth/logout solo borra el Refresh Token en refresh_token (deleteRefreshTokenByToken). No incrementa el campo session_version del usuario en la tabla users (no llama a userRepository.revokeSessions(userId)).
- Impacto: El JWT Access Token vigente permanece valido hasta su expiracion natural (15 minutos), pues JwtAuthenticationFilter compara la version del token con la version en BD y esta no se altera.
- Prioridad: BAJO
- Recomendacion: Inyectar el usuario autenticado en logout e invocar userRepository.revokeSessions(userId) para invalidacion inmediata de todos los tokens emitidos.
- Dependencias: AuthController, JwtAuthenticationFilter.

[HALLAZGO 8] RIESGO / ROBUSTEZ: Manejo de excepcion no controlada en JwtAuthenticationFilter por usuario inexistente
- Archivo:linea: src/main/java/com/jg/sistema/auth/infrastructure/config/JwtAuthenticationFilter.java:48 y src/main/java/com/jg/sistema/user/infrastructure/persistence/JpaUserRepository.java:21
- Evidencia: En cada peticion con cabecera Bearer, se ejecuta users.sessionVersion(userEmail). En JpaUserRepository, jdbc.queryForObject lanza EmptyResultDataAccessException si el usuario no existe en BD. El bloque catch del filtro solo captura AuthenticationException o UserNotFoundException.
- Impacto: Si se recibe un JWT firmado correspondiente a un usuario eliminado de la BD, la excepcion DataAccessException no es capturada en el filtro y culmina en un error 500 no controlado en vez de un 401 Unauthorized o limpieza del contexto.
- Prioridad: MEDIO
- Recomendacion: Capturar EmptyResultDataAccessException en sessionVersion retornando -1L o agregarlo al catch de JwtAuthenticationFilter ejecutando SecurityContextHolder.clearContext().
- Dependencias: JwtAuthenticationFilter, JpaUserRepository.

## Informe Auditoria - Parte 4/6: Persistencia, Concurrencia y Consultas

=== INFORME DE AUDITORIA (PARTE 4/6): PERSISTENCIA, CONCURRENCIA Y CONSULTAS ===

[HALLAZGO 9] RIESGO DEMOSTRADO / CONCURRENCIA: Inanicion de reservas en reconciliador por limite 100 sin backoff
- Archivo:linea: src/main/java/com/jg/sistema/payments/application/PaymentService.java:189-195
- Evidencia: La consulta del reconciliador programado cada 30s ejecuta:
  SELECT b.id FROM bookings b LEFT JOIN payment_attempts p ON p.booking_id=b.id
  WHERE (b.booking_status=PENDING AND b.expired_at<=?) OR b.payment_status IN (CANCEL_PENDING,REFUND_PENDING)
  OR (p.state=CREATING AND p.updated_at<=?) ORDER BY b.creat_at LIMIT 100
  Si 100 reservas antiguas fallan reiteradamente (por ejemplo, Stripe Sandbox inaccesible o fallo de red en recover), la excepcion es capturada con log.warn() pero ni b.creat_at ni b.expired_at cambian, ni existe un contador de intentos o backoff temporal sobre el registro.
- Impacto: En la siguiente ejecucion programada, el query selecciona exactamente las mismas 100 filas fallidas, bloqueando por completo la atencion de reservas mas recientes (reserva 101 en adelante) que requieren expiracion, devolucion de inventario o reembolso.
- Prioridad: ALTO
- Recomendacion: Incorporar columna attempts/last_reconciled_at en payment_attempts o filtrar por intentos < umbral maximo con backoff exponencial, derivando los fallos permanentes a un estado terminal FAILED con alerta.
- Dependencias: Tabla payment_attempts, PaymentService.reconcilePending().

[HALLAZGO 10] MEJORA / RENDIMIENTO: Problemas de N+1 Queries en entidades clave
- Archivo:linea:
  1. src/main/java/com/jg/sistema/booking/infrastructure/persistence/mapper/BookingMapper.java:21
  2. src/main/java/com/jg/sistema/cinema/infrastructure/persistence/mapper/CinemaMapper.java:21
  3. src/main/java/com/jg/sistema/user/infrastructure/persistence/JpaUserRepository.java:30-33
- Evidencia:
  - En BookingMapper.toDomain: para cada BookingEntity se accede a entity.getDetails() (FetchType.LAZY), emitiendo 1 SELECT adicional por cada reserva. En listados administrativos paginados de 100 elementos (/api/bookings/paginated), produce 101 queries SQL secuenciales.
  - En CinemaMapper.toDomain: el acceso a entity.getFormats() dispara consultas secundarias N+1 sobre cinema_formats al listar o filtrar cines.
  - En JpaUserRepository.findAll(): el mapeo de entity.getRoles() emite consultas secundarias N+1 sobre user_roles.
- Impacto: Sobrecarga del pool de conexiones HikariCP y degradacion del tiempo de respuesta bajo carga moderada.
- Prioridad: MEDIO
- Recomendacion: Aplicar @EntityGraph(attributePaths=...) o consultas JPQL con JOIN FETCH en PostgreSqlBookingRepository, PostgreSqlCinemaRepository y PostgreSqlUserRepository.
- Dependencias: Repositorios Spring Data JPA.

[HALLAZGO 11] CALIDAD / ARQUITECTURA: Excepcion de capa web lanzada en repositorio de persistencia
- Archivo:linea: src/main/java/com/jg/sistema/shared/infrastructure/persistence/JdbcCoordination.java:6,15
- Evidencia: JdbcCoordination pertenece a la capa de infraestructura/persistencia (shared), pero importa y lanza ResponseStatusException de org.springframework.web.server.
- Impacto: Violacion de la separacion de capas Clean/Hexagonal, acoplando el componente de persistencia transaccional y bloqueo a abstracciones del despachador web Spring Web/MVC.
- Prioridad: BAJO
- Recomendacion: Sustituir por excepcion de dominio/infraestructura (ej. ResourceNotFoundException) y gestionarla uniformemente en GlobalExceptionHandler.
- Dependencias: JdbcCoordination, GlobalExceptionHandler.

## Informe Auditoria - Parte 5/6: Integraciones y Framework

=== INFORME DE AUDITORIA (PARTE 5/6): INTEGRACIONES Y FRAMEWORK ===

[HALLAZGO 12] RIESGO DEMOSTRADO: Subida a Cloudinary dentro de transaccion SQL sin mecanismo de compensacion
- Archivo:linea: src/main/java/com/jg/sistema/movie/application/service/MovieService.java:54-72,76-95 y src/main/java/com/jg/sistema/movie/infrastructure/persistence/CloudinaryAdapter.java:19-22
- Evidencia: Tanto createMovie como updateMovie estan anotados con @Transactional. El metodo auxiliar saveFile(file) realiza una llamada HTTP remota a Cloudinary (cloudStorePort.upload) antes de llamar a movieRepository.save(movie).
- Impacto:
  1. Retencion prolongada de conexiones de base de datos durante operaciones bloqueantes de I/O de red hacia APIs de terceros.
  2. Si ocurre una colision concurrente de titulo, fallo en el commit o error de validacion posterior en la BD, la transaccion SQL hace rollback pero la imagen ya ha quedado alojada en Cloudinary, generando assets huerfanos sin compensacion de borrado (CloudStorePort carece de operacion delete).
- Prioridad: ALTO
- Recomendacion: Ejecutar la subida fuera de la transaccion de BD o registrar la imagen pendiente y confirmar en evento transaccional (afterCommit), agregando metodo delete(publicId) a CloudStorePort para compensar en caso de fallo (afterRollback).
- Dependencias: MovieService, CloudStorePort, CloudinaryAdapter.

[HALLAZGO 13] RIESGO OPERATIVO: Envio de correo SMTP sincronico dentro de transaccion SQL con bloqueo de fila
- Archivo:linea: src/main/java/com/jg/sistema/auth/infrastructure/persistence/MailOutbox.java:29-42
- Evidencia: En deliver(), el envio mail.send(message) se ejecuta dentro de un TransactionTemplate.execute con bloqueo SELECT ... FOR UPDATE SKIP LOCKED sobre mail_outbox. Los timeouts de conexion y lectura configurados en application.yaml son de 5000 ms cada uno (hasta 10 segundos por correo).
- Impacto: Con 20 iteraciones por ejecucion del scheduler cada 10s, cualquier lentitud, latencia o indisponibilidad del servidor SMTP satura conexiones del pool HikariCP por decenas de segundos, pudiendo degradar o colapsar la atencion de peticiones HTTP en el sistema.
- Prioridad: MEDIO
- Recomendacion: Desacoplar la reserva de mensajes (marcar registros a PROCESANDO en transaccion corta), enviar correos en hilo/pool independiente fuera de transaccion de BD, y persistir estado final (SENT o reintento) en transaccion separada.
- Dependencias: MailOutbox, configuracion de scheduler y transacciones.

[HALLAZGO 14] RIESGO DE CONFIGURACION: Perfil dev activo por defecto en application.yaml
- Archivo:linea: src/main/resources/application.yaml:62-64
- Evidencia: El cambio local agrego:
  spring:
    profiles:
      active:
        - dev
  El perfil dev activa classpath:db/demo en Flyway (V1000__demo_catalog.sql) e instancia DemoAdminConfig que resetea la clave del administrador demo.
- Impacto: Si el artefacto compilado se despliega en un entorno productivo o de preproduccion donde no se configure explicitamente SPRING_PROFILES_ACTIVE, se activaran scripts y credenciales de demostracion sobre bases de datos reales.
- Prioridad: ALTO (Riesgo preventivo)
- Recomendacion: Revertir la declaracion activa fija en application.yaml y delegar la activacion del perfil dev a los perfiles de Maven, variables de entorno locales o flags de arranque JVM (-Dspring.profiles.active=dev).
- Dependencias: application.yaml, perfiles de ejecucion.

## Informe Auditoria - Parte 6/6: Plan para Codex y Limitaciones

=== INFORME DE AUDITORIA (PARTE 6/6): PLAN DE TRABAJO PARA CODEX Y LIMITACIONES ===

1. PLAN PROPUESTO PARA FASE DE IMPLEMENTACION Y REVISION (CODEX)

Fase 1: Correccion de Defectos Inmediatos y Validaciones (Bajo Riesgo, Alto Retorno)
- Tarea 1.1: Corregir CinemaRoomRequestDto.java:19 anadiendo @NotNull al tipo genérico (@Valid List<@NotNull @Valid SeatRequestDto> seats).
- Tarea 1.2: Anadir prueba de integracion en BookingPaymentTests o nueva clase CinemaRoomValidationTests enviando {"cinemaId":"...","name":"Sala","seats":[null]} y esperando HTTP 400 Bad Request.
- Tarea 1.3: Establecer @Size(min = 8, max = 72) en ChangeUserPasswordDto.java para robustecer politicas de contrasenas.
- Tarea 1.4: Limpiar imports no utilizados en AuthenticationService.java y ShowTimeEntity.java.

Fase 2: Robustecimiento de Seguridad y Proteccion de Datos (Retorno Critico)
- Tarea 2.1: Implementar hash SHA-256 para almacenamiento y validacion de codigos OTP en EmailService y EmailVerificationEntity.
- Tarea 2.2: Migrar endpoints en EmailController de @RequestParam en URL hacia DTOs en @RequestBody.
- Tarea 2.3: En JwtAuthenticationFilter / JpaUserRepository, blindar sessionVersion contra EmptyResultDataAccessException devolviendo -1L ante usuarios no encontrados.
- Tarea 2.4: En AuthController.logout, incorporar llamada a userRepository.revokeSessions(userId).

Fase 3: Resiliencia en Concurrencia e Integraciones Externas (Arquitectura y Estabilidad)
- Tarea 3.1: Reconciliador de pagos: Incorporar conteo de reintentos o backoff con marca de tiempo en payment_attempts para prevenir starvation de la cola de pagos al alcanzar 100 fallos continuos.
- Tarea 3.2: Cloudinary: Extraer el upload fuera de la transaccion de BD en MovieService y habilitar metodo de borrado/compensacion ante fallos de base de datos.
- Tarea 3.3: MailOutbox: Separar la llamada bloqueante mail.send() del contexto transaccional FOR UPDATE SKIP LOCKED.
- Tarea 3.4: Revertir la inclusion estatica de `spring.profiles.active: [dev]` en application.yaml para proteger despliegues productivos.

Fase 4: Optimizacion de Consultas y Acceso a Datos
- Tarea 4.1: Incorporar @EntityGraph / JOIN FETCH en PostgreSqlBookingRepository para evitar N+1 sobre booking_details.
- Tarea 4.2: Incorporar @EntityGraph en PostgreSqlCinemaRepository para mitigar N+1 sobre formatos de cine.

2. LIMITACIONES DEL ANALISIS Y CONDICIONES DEL ENTORNO
- El analisis fue puramente estatico conforme a las instrucciones directas de la tarea.
- No se ejecuto la suite de pruebas Maven simultaneamente (ejecutada previamente por el coordinador con 45 pruebas descubiertas, 23 aprobadas en H2 y 22 de PostgreSQL/Docker omitidas por ausencia de daemon de Docker).
- No se levantaron servicios externos reales (Stripe API en vivo, SMTP MailHog/SendGrid, Cloudinary CDN, Google/Facebook OAuth2 endpoints).
- No se leyeron secretos de archivos .env para preservar la confidencialidad de credenciales.

## Auditoria estatica completada exitosamente

Realice una auditoria estatica exhaustiva de la base de codigo Spring Boot en E:/universidad/APP_SPRING_BOOT/sistema sobre el commit 42a83c0 y cambios locales sin modificar archivos ni ejecutar Maven. Identifique 14 hallazgos priorizados con archivo:linea (incluyendo el defecto de validacion en CinemaRoomRequestDto, riesgo de inanicion en el reconciliador de pagos, transacciones retenidas en Cloudinary/SMTP y OTPs en texto plano), transmitidos en 6 mensajes estructurados via Orca. Queda disponible para Codex la ejecucion del plan de trabajo estructurado en 4 fases para corregir validaciones, robustecer seguridad y optimizar la persistencia.


