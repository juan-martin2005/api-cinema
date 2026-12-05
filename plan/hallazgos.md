# Hallazgos consolidados

Estado: consolidado por Codex, con ambos planes corregidos revisados. Evidencia estática salvo donde se indique ejecución. Rutas Java relativas a src/main/java/com/jg/sistema.

## 1. Hallazgos Codex

| ID / prioridad / naturaleza | Problema y evidencia verificable | Impacto | Recomendación y dependencias | Responsable |
|---|---|---|---|---|
| A01 Alto, riesgo de configuración | src/main/resources/application.yaml:62-64 activa dev; application-dev.yaml:3 incorpora db/demo. README describe arranque sin perfil sin demo. Introducido por diff local. | Un arranque sin selección externa puede incorporar datos demo y configuración dev. No demuestra que producción esté afectada. | Quitar activación global en cambio separado; activar dev explícitamente en entorno local; pruebas de resolución sin perfil/dev/prod antes. | Antigravity, revisión Codex |
| A02 Medio, deuda arquitectónica | payments/application/PaymentService.java:24 y :187-199 combina SQL, transacciones, estados, autorización y scheduler; usa ResponseStatusException. OAuthAccountService y AuthRateLimiter también usan JDBC. | Cambiar esquema o protocolo afecta reglas; pruebas requieren contexto/BD. | Extraer primero acceso persistente detrás de puerto y separar scheduler; preservar límites transaccionales, idempotencia y contratos. Depende de regresiones PostgreSQL. No convertir a microservicios. | Antigravity; Codex define contrato |
| A03 Alto, riesgo de disponibilidad bajo condición | PaymentService.java:189 selecciona siempre los primeros 100 por creat_at; catch mantiene pendientes, sin next_attempt/cursor. | Si 100 reservas antiguas fallan persistentemente, posteriores candidatas pueden quedar sin reconciliar en cada ciclo. No reproducido con carga. | Caso con 101 pendientes y fallo persistente; introducir selección justa y backoff durable. Migración nueva si añade campos. | Antigravity + OpenCode |
| A04 Medio, riesgo de consistencia externa | movie/application/service/MovieService.java:58,71,81,94,113 sube póster antes de guardar BD; puerto solo devuelve Map y no hay compensación. | Fallo posterior al upload puede dejar recursos huérfanos; actualización retiene antiguas imágenes. | Persistir identidad del recurso y diseñar compensación/recolección; simular fallo BD tras upload. No borrar archivos compartidos sin trazabilidad. | Antigravity |
| A05 Medio, límite de verificación | PostgresBookingTests.java:10 permite omitir sin Docker. audit-test.log confirma 22 omitidos; CI ejecuta verify sin comprobar explícitamente omitidos. | Build verde no garantiza PostgreSQL, migraciones ni Redis real. | Preflight Docker y comprobar suite PostgreSQL no omitida en CI; conservar omisión local explícita. Depende de runner con Docker. | OpenCode |
| A06 Medio, riesgo de escalabilidad | auth/infrastructure/persistence/MailOutbox.java:29-37 mantiene transacción y bloqueo durante mail.send. | Latencia SMTP ocupa conexiones; fallo entre envío y commit permite duplicados. SKIP LOCKED ya evita competir por fila durante selección. | Documentar entrega al menos una vez y medir; si se requiere concurrencia alta, usar reclamación con lease y reintentos. No sacar envío de transacción sin mecanismo de reclamación. | Antigravity |
| A07 Medio, riesgo de crecimiento | ShowTimeController.java:36-38 devuelve todas las funciones; JpaBookingRepository.java findAll/findByUserId materializa listas. Existen también endpoints paginados. | Memoria, respuesta y consultas crecen con datos; no hay medición de lentitud ni N+1 confirmada. | Medir cardinalidad y consultas; añadir alternativas paginadas compatibles y migrar clientes antes de retirar listas. | Antigravity + OpenCode |
| A08 Bajo, limpieza | auth/application/service/AuthenticationService.java:11 importa AuthResponseDto sin usarlo; servicio retorna TokenPair. | Ruido de lectura, no dependencia funcional del contrato. | Retirar import y otros imports muertos con compilación. No extraer un DTO que ya está separado. | OpenCode |

## 2. Clasificación y límites

No se ha demostrado un hallazgo crítico. Alto no significa explotación, pérdida de datos ni incidente observado. No se ejecutó carga ni integración externa real. Las recomendaciones no se han implementado.

La política de rutas públicas se complementa con @PreAuthorize en escrituras: permitAll por sí solo no demuestra acceso administrativo anónimo. El repositorio refresh aplica PESSIMISTIC_WRITE; no atribuir una carrera por ausencia de bloqueo. Redis usa transactionAware, por lo que no se afirma invalidación previa al commit.

## 3. Validación de entrada reproducida

**A09 Medio, defecto reproducido en validador y mapper.** CinemaRoomRequestDto.java:22 permite elementos null en seats: @Valid no exige no nulidad. Un DTO con seats=[null] devuelve cero violaciones; CinemaRoomMapper.toDomain termina en NullPointerException (SeatMapper desreferencia DTO). Evidencia ejecutada en plan/null-seat-probe.log con clases compiladas y Hibernate Validator real; no se ejecutó petición HTTP.

Impacto: entrada inválida administrativa supera validación y falla al mapear, en lugar de rechazarse limpiamente. Recomendación: List<@NotNull @Valid SeatRequestDto>, prueba HTTP con ADMIN que espere 400 y ninguna escritura. Dependencias: conservar validación de coordenadas y duplicados; no requiere migración. Responsable: Antigravity implementa, OpenCode verifica.

## 4. Hallazgos incorporados tras contrastar ambos agentes

| ID / prioridad / naturaleza | Evidencia y problema | Impacto | Recomendación / dependencia | Agente |
|---|---|---|---|---|
| A10 Alto, validación inconsistente confirmada | user/infrastructure/controller/dto/ChangeUserPasswordDto.java:5-9 solo NotBlank; UserService.java:129-150 no limita longitud. config-probe.log: contraseña x produce 0 violaciones. | Permite debilitar contraseña respecto a regla 8–72 del registro; no se ejecutó cambio HTTP. | Regla compartida y pruebas 7/8/72/73 y UTF-8 frente límite BCrypt; conservar revocación. | Antigravity + pruebas OpenCode |
| A11 Medio, desalineación documental | ApiEmailDoc.java:18,30 declara PATH mientras EmailController.java:24,31 usa RequestParam. ApiBookingDoc.java:96-118 promete confirmar pago y cancelación 400; PaymentService.java:90-111 reconcilia y usa 409. | Contratos orientan incorrectamente a consumidores. No se exportó OpenAPI ni se demostró fallo de cliente generado. | Corregir anotaciones al comportamiento actual; snapshot OpenAPI por MockMvc. Sin cambiar transporte de email en este lote. | OpenCode |
| A12 Medio, desalineación documental | ApiUserDoc.java:26,40 y ApiCinemaRoomDoc.java:26,37 declaran ApiResponseDTO en GET que retornan DTO/lista; ApiAuthDoc.java:49 declara 400 para refresh expirado que handler mapea 401. | Tipos y códigos documentados incorrectos. | Alinear respuestas, códigos y permisos documentados; pruebas de contrato; mantener política actual. | OpenCode |
| A13 Medio, consistencia HTTP | JwtAuthenticationEntryPoint.java:19-25 escribe details sin status, ErrorResponse.java:3 contiene status; GlobalExceptionHandler no maneja explícitamente JSON inválido. | Clientes necesitan varias formas de error. Ausencia de handler no demuestra 500. | Capturar formas actuales y normalizar de manera compatible; preservar 400/413/415 propios de cada error. | Antigravity + OpenCode |
| A14 Medio, limitación funcional estática | CinemaRoomService.java:91-96 elimina sala directamente; CinemaRoomEntity no tiene cascada seats; V1:10 restringe FK y DTO exige asientos. | Salas creadas por API no se pueden borrar mientras tengan asientos, aunque no tengan funciones. No se ejecutó DELETE. | Caracterizar 409 actual; por defecto preservar bloqueo e historial y documentar. Borrado seguro de sala sin funciones exige decisión explícita y prueba concurrente. | Antigravity, criterio Codex |
| A15 Medio, brecha de pruebas | test-schema.sql:6,10 omite índices únicos LOWER(name/title) presentes en V1:7,12. | H2 no protege los mismos duplicados que PostgreSQL. | Mantener pruebas rápidas y añadir duplicados en suite PostgreSQL obligatoria; no forzar SQL PostgreSQL a H2. Depende A05. | OpenCode |
| A16 Medio, defensa adicional | EmailService.java:38-50 y MailOutbox guardan OTP/cuerpo claros; EmailController.java:24 permite parámetros de solicitud. | Exposición si se compromete BD o si un cliente envía secretos en query y un proxy los registra; no se observó filtración. | Diseñar hash con secreto externo y retención/cifrado de outbox; JSON solo con compatibilidad de clientes. SHA256 simple no basta ante 1 millón de valores posibles. | Antigravity, revisión Codex |
| A17 Bajo, documentación/limpieza | ApiMovieDoc.java:53,81 dice filesystem; CloudinaryAdapter implementa upload remoto; PaginationUtils sin llamadas y handler comentado. | Confusión y mantenimiento. | Corregir descripción y eliminar únicamente código privado sin referencias; sin pruebas que solo comprueben texto literal. | OpenCode |

## 5. Descartes y decisiones conservadas

- Facebook sin scope explícito NO es defecto demostrado: CommonOAuth2Provider instalado aporta public_profile y email. Reproducción: config-probe.log. No se probó login real con Facebook.
- SeatRequestDto sí tiene Positive/PositiveOrZero y FormatRequestDto DecimalMin; la capacidad de sala deriva de seats.size(). Se rechazan las afirmaciones contrarias del informe original OpenCode.
- El rate limiter cuenta todos los intentos como indica README. Contar solo fallidos es una decisión diferente, no corrección autorizada.
- Formatos requieren autenticación por configuración. Ausencia de SecurityRequirement en documentación no prueba requisito público; documentar política actual.
- PEN fijo es alcance explícito. No introducir multimoneda, renombrar creatAt, retirar languages ni cambiar rutas por esta auditoría.
- Logout revoca refresh; invalidar todos los access tokens cambia semántica y dispositivos afectados. Diferido.
- Usuario ya inexistente se rechaza en UserDetailsService antes de sessionVersion. Solo una carrera entre lecturas podría alcanzar el caso citado por Antigravity; no es defecto ordinario reproducido.
- N+1 es hipótesis razonable por mapeo de relaciones lazy, pero no se han medido 101 consultas. Optimizar tras instrumentar; no usar fetch join de colección paginada sin estrategia de paginación correcta.
- Límites de reintento nunca justifican declarar pagado/reembolsado/fallido un resultado financiero ambiguo ni liberar sus asientos. Conservar estado pendiente y alertar.
- No reescribir V1001 aplicado para eliminar índices redundantes. Validar catálogo PostgreSQL y crear migración nueva si procede.
- Las listas de 14 y 39 hallazgos originales no se suman: contienen duplicados, supuestos y discrepancias. Este registro consolidado prevalece.


