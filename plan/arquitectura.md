# Arquitectura y cobertura

## 1. Referencia

Copia de trabajo sobre 42a83c0d3b58e5286667a42bda0c7184f97e65f9, con cuatro cambios locales previos. Ver baseline.diff. Nueve módulos y 225 archivos Java principales. Inventario HTTP en endpoints.txt; dependencias de aplicación/dominio en dependencias.txt.

## 2. Organización

Monolito modular Maven. Los módulos de catálogo siguen controlador/DTO → puertos de entrada → servicios → puertos de salida → adaptadores JPA → PostgreSQL. El dominio usa records; entidades JPA y DTOs permanecen separados. Hay relaciones de dominio y persistencia entre módulos; no son servicios desplegables independientes.

| Módulo | Responsabilidad | Dependencias relevantes |
|---|---|---|
| auth | Login, refresh, OTP, OAuth, limitación y correo | user, JDBC, JWT, BCrypt, SMTP |
| user | Registro, administración, estado y contraseña | puertos de cifrado auth, roles |
| cinema | Cines y formatos/precios | persistencia JPA |
| cinema_room | Salas, capacidad, distribución y asientos | cinema |
| movie | Catálogo, filtros, póster | Cloudinary, Redis, coordinación JDBC |
| show_time | Horarios, formato, solapamientos | movie, cinema_room, cinema, coordinación |
| booking | Reservas, detalle, permisos, ocupación y totales | show_time, user, formatos, asientos, payments |
| payments | Checkout, webhook, reconciliación y devolución | booking, user, JDBC, Stripe |
| shared | Reloj, caché, bloqueos, errores y OpenAPI | Spring/JDBC/Redis |

Aplicación conoce Spring (transacciones, paginación y multipart). PaymentService, OAuthAccountService y AuthRateLimiter usan JDBC directamente; PaymentService y otros servicios generan excepciones HTTP. Es una arquitectura de puertos y adaptadores parcial, no hexagonal estricta. La extracción a microservicios no se justifica con los datos disponibles.

## 3. Flujos y decisiones que conservar

- Registro local asigna USER; login valida contraseña y cuenta activa/verificada. JWT consulta usuario vigente; cambios de contraseña/estado revocan sesiones. Refresh se rota; OAuth emite código temporal y exige vinculación explícita para cuenta local.
- Reservar bloquea función, valida anticipación y asientos de sala, calcula precio desde formato y persiste reserva/detalle/ocupación en transacción. La PK compuesta de seat_occupations es la última defensa de exclusividad.
- Checkout persiste intento y vencimiento; la llamada externa usa idempotencia. Firma, metadatos, moneda e importe se comprueban antes de confirmar. Retorno del navegador no acredita pago.
- Cancelación y pago tardío usan estados pendientes de devolución. La reconciliación persiste progreso y retiene inventario cuando el resultado externo es ambiguo.
- Crear función bloquea película y sala; actualización protege reservas activas. Cambio de duración protege funciones futuras. Clock usa America/Lima.
- Flyway administra esquema; Hibernate valida. Redis es caché con fallback, no fuente de disponibilidad. RedisCacheManager es transactionAware.
- Outbox es durable, con reintentos y selección FOR UPDATE SKIP LOCKED. El envío SMTP ocurre dentro de su transacción: entrega al menos una vez, sin garantía exactamente una vez.

## 4. Compatibilidad

Conservar rutas, DTOs, UUIDs, autoridad ADMIN, estados y códigos HTTP. No renombrar creat_at/creatAt ni corregir nombres públicos sin analizar clientes y migración. No reemplazar listas existentes por páginas silenciosamente. No modificar migraciones aplicadas; cambios de esquema futuros requieren nueva versión y prueba de actualización.

Aplicar SOLID por comportamiento: puertos de entrada pequeños favorecen segregación; separar persistencia y estados de PaymentService favorecería responsabilidad única e inversión de dependencias. No hay evidencia suficiente para declarar violaciones de sustitución de Liskov. El dominio concentra pocas invariantes y permite referencias parciales con withId: documentar esas convenciones antes de endurecer constructores.

## 5. Cobertura observada

Comando: .\mvnw.cmd -B verify -Dspring.profiles.active=test -Dspring.config.import=

Resultado: BUILD SUCCESS. 45 casos descubiertos: 23 ejecutados, 0 fallos, 0 errores, 22 omitidos. Fuente: audit-test.log y XML Surefire. No se calcula porcentaje de cobertura de líneas: no se instrumentó JaCoCo.

| Área | Evidencia existente | Pendiente prioritario |
|---|---|---|
| Reservas/precio/permisos | BookingPaymentTests | Matriz HTTP anónimo/USER/ADMIN y límites DTO |
| Concurrencia | Dos casos H2: asiento y solapamiento | Ejecutar heredados PostgreSQL y ampliar carreras cancelación/checkout |
| Pagos | Duplicado, importe, timeout, tardío y devolución | Gateway real sandbox, red, reconciliador programado y concurrencia |
| Seguridad | JWT, refresh, OAuth, OTP | Flujos HTTP completos, normalización, revocación concurrente |
| Caché | Serialización y actualización | Caída/recuperación Redis e invalidación fallida |
| Catálogo/salas | Coordenadas, paginación, renombrado | CRUD y errores de dependencias, Cloudinary y compensación |
| Migraciones | Dos casos PostgreSQL escritos | Ambos omitidos localmente; base vacía y legado con datos conflictivos |
| Arranque | contextLoads test | Selección de perfiles sin importar secretos |

Las pruebas de pago usan PaymentGateway simulado; no prueban conectividad Stripe. H2 usa esquema SQL independiente y Flyway desactivado. La suite PostgreSQL hereda 20 casos y añade dos, todos omitidos en esta ejecución.
