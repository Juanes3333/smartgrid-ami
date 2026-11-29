# monolito-base

Implementación monolítica de línea base: un único proceso, sin colas ni distribución de carga. El análisis del año histórico se ejecuta de forma secuencial.

**Estado:** pendiente. Lo sube Persona 3 (`docs/coordinacion/PENDIENTES_EQUIPO.md`, 3.1).

- **Análisis histórico (R7):** se invoca directamente con `EnergyLossAnalysisService.run(...)` de [`src/analitica-r7`](../analitica-r7). Cómo hacerlo: [`docs/r7/INTEGRACION_R7.md`](../../docs/r7/INTEGRACION_R7.md).
- **Línea base medida del análisis anual, secuencial:** 7 min 42 s en 205m05. Ver [`resultados/r7/anual_2025/`](../../resultados/r7/anual_2025).
