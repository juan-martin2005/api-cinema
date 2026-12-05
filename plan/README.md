# Auditoría del backend sistema

## 1. Resultado y evidencias

Auditoría de la copia de trabajo actual, sin corregir código ni configuración. La compilación y 23 pruebas terminaron correctamente; 22 pruebas PostgreSQL se omitieron por falta de Docker. No se validaron servicios externos reales.

- [Mapa arquitectónico y matriz de cobertura](arquitectura.md).
- [Hallazgos, riesgos y recomendaciones](hallazgos.md).
- [Distribución de trabajo y secuencia](estrategia.md).
- [Revisión de planes de agentes](revision-planes.md).
- [Log de verificación](audit-test.log).
- [Reproducción del defecto de asientos nulos](null-seat-probe.log).
- [Inventario de rutas y permisos](endpoints.txt).
- [Referencia inicial de cambios locales](baseline.diff).

## 2. Interpretación

Hay protecciones relevantes que conservar: separación de DTO y entidades, permisos por método y propietario, ocupación transaccional, confirmación verificable e idempotente del pago, outbox y migraciones versionadas. La principal deuda arquitectónica es la concentración de SQL, estados y coordinación en algunos servicios.

Se reprodujeron brechas de validación en creación de salas y cambio de contraseña (Validator/mapper, sin petición HTTP). Los riesgos de perfil dev por defecto y reconciliación sin selección justa requieren atención. No se ha demostrado pérdida de datos ni una vulnerabilidad crítica.

## 3. Estado multiagente

Run Orca run_eeb5c031a334. Codex: arquitectura y verificación. Antigravity: implementación. OpenCode con DeepSeek V4.1 Flash Free: calidad y documentación. Ambas auditorías y ambas revisiones de planes completadas. Originales conservados en antigravity.md y opencode.md; prevalece el dictamen consolidado. La liberación de un terminal antiguo quedó sin verificar tras cambio de runtime, documentada en revision-planes.md.

