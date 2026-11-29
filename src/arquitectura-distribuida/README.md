# arquitectura-distribuida

Implementación distribuida refinada según el Deployment de [`docs/arquitectura/deployment/`](../../docs/arquitectura/deployment).

**Estado:** estructura base subida por Persona 3. Todavía no hay transporte implementado.

- **`config/rabbitmq-definitions.json`:** exchange `AMIExchange` (direct, durable), seis colas durables con DLQ y sus routing keys. Importarlo solo en un broker o vhost de pruebas autorizado.
- **`BrokerTopology`:** nombres compartidos de exchange, colas y routing keys.
- **Paquete `analytics`:** `AnalysisTask` (tarea JSON propuesta), `AnalysisStatus` y `AnalysisCoordinatorPort` (inicio y consulta de un análisis, sin implementar).
- **Dependencias:** `analitica-r7`, `com.rabbitmq:amqp-client` 5.22.0 y Jackson 2.18.3. Las versiones no están verificadas contra el broker real.
- **Configuración prevista:** `AMI_RABBIT_HOST`, `AMI_RABBIT_PORT`, `AMI_RABBIT_USER`, `AMI_RABBIT_PASSWORD` y `AMI_RABBIT_VHOST`. Las credenciales no se suben al repositorio.

Compilar: `(cd ../analitica-r7 && mvn install) && mvn package`.

**Histórico (R7):** patrón Coordinator-Worker con particiones por mes.
- La lógica del coordinador, del worker y del agregador ya está implementada y validada en [`src/analitica-r7`](../analitica-r7), paquete `distributed`.
- **Pendiente (Persona 2):** adaptadores RabbitMQ de `EnergyAnalysisCoordinator`, `EnergyAnalysisWorker` y `ResultAggregator`, cuando se cierre el esquema del resultado.
- Diseño: [`docs/r7/ANALYTICS_DESIGN.md`](../../docs/r7/ANALYTICS_DESIGN.md) §8–9.
