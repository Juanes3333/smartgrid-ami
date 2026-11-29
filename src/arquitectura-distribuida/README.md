# arquitectura-distribuida

Implementación distribuida refinada según el Deployment de [`docs/arquitectura/deployment/`](../../docs/arquitectura/deployment).

**Estado:** pendiente. Persona 3 sube la estructura base (ingesta y broker RabbitMQ) en `docs/coordinacion/PENDIENTES_EQUIPO.md`, 3.6.

**Histórico (R7):** patrón Coordinator-Worker con particiones por mes.
- La lógica del coordinador, del worker y del agregador ya está implementada y validada en [`src/analitica-r7`](../analitica-r7), paquete `distributed`.
- Falta el adaptador RabbitMQ (pendiente 3.3 y 3.4).
- Diseño: [`docs/r7/ANALYTICS_DESIGN.md`](../../docs/r7/ANALYTICS_DESIGN.md) §8–9.
