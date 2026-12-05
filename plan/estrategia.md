# Estrategia de trabajo posterior

Este documento distribuye correcciones propuestas; no las autoriza ni las implementa en esta auditoría.

## 1. Secuencia

| Ola | Trabajo | Dueño | Dependencias y aceptación |
|---|---|---|---|
| 0 | Congelar referencia, matriz de contratos y regresiones | Codex + OpenCode | Diff local preservado; baseline de pruebas y limitaciones explícitas |
| 1A | Perfil dev explícito | Antigravity | Verificar resolución sin perfil, dev y prod sin servicios reales; no modificar .env |
| 1B | Validación null en asientos y contrato 400 | Antigravity, pruebas OpenCode | Caso mínimo reproducido; éxito y errores existentes conservados |
| 1C | Gate CI PostgreSQL y contratos HTTP | OpenCode | Docker disponible, 22 casos PostgreSQL ejecutados sin omisión; permisos y DTOs negativos |
| 2 | Reconciliación justa y fallos persistentes | Antigravity, diseño Codex | Test con 101 reservas; idempotencia y ocupación preservadas; nueva migración si precisa estado |
| 3 | Extraer persistencia y scheduler de pagos | Antigravity | Ola 2 y regresiones completas; mismos contratos y transiciones; cambios pequeños |
| 4 | Cloudinary, rendimiento, outbox y documentación | Dueño según hallazgo | Medir antes de optimizar; compensación verificable; sin garantías exactamente una vez |

## 2. Reglas de coordinación

Codex mantiene el plan y revisa contratos, migraciones y cambios entre módulos. Antigravity posee implementación backend. OpenCode posee pruebas y documentación. Un solo editor por archivo; si una prueba acompaña cambio backend, OpenCode entrega primero especificación o trabaja en archivos separados acordados.

Cada tarea Orca debe indicar referencia, objetivo, archivos permitidos, invariantes, dependencias y criterio verificable. El trabajo independiente puede ejecutarse en paralelo; las modificaciones sobre PaymentService, esquema y estados requieren secuencia. No crear ramas ni worktrees durante la auditoría; al implementar, revisar que cada checkout incluya la referencia acordada y no pierda los cambios locales.

Cada hallazgo mantiene un único ID. Una entrega worker_done requiere leer el informe completo y contrastar el código, no basta el resumen. Si hay truncamiento, solicitar mensaje completo o partes numeradas. No aprobar por silencio. Solicitar revisión con observación concreta y criterio de aceptación; conservar original, respuesta y decisión.

## 3. Verificación de cambios futuros

Regresión pertinente por cambio, Maven verify y PostgreSQL obligatorio para persistencia/concurrencia. Probar 401/403/409 y forma de errores, no solo servicios. Para migraciones, base vacía y copia aislada del legado; no ejecutar repair/baseline/clean en datos existentes. Sandbox externo solo con configuración y alcance específicos.

No desplegar ni activar Stripe live como consecuencia de esta auditoría. Introducir métricas de antigüedad y número de pendientes de reconciliación, fallos de devolución y outbox agotada cuando se planifique operación; no registrar secretos ni contenido sensible.

## 4. Ajuste tras revisión multiagente

Añadir A10 (política de contraseña) a ola 1B. Añadir A11/A12 (contratos) y caracterización A13 (errores) a ola 1C. A14 conserva 409 de eliminación mientras no se acuerde borrado seguro. A16 queda como diseño de defensa adicional, sin cambiar logout ni transporte actual en la primera iteración. A17 es limpieza independiente. Aplican los descartes de hallazgos.md, que prevalecen sobre planes originales de agentes.
