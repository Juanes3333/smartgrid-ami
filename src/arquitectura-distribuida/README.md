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
- **Adaptadores (Persona 2), paquete `analytics`:**
  - `EnergyAnalysisCoordinator`, `EnergyAnalysisWorker` y `ResultAggregator`: la lógica de cada rol, sin transporte;
  - `AnalysisMessages`: el JSON de tarea y de resultado. `quality` va como `{"counts": {...}, "samples": {...}}`;
  - `AnalyticsCoordinatorNode` (coordinador y agregador) y `AnalyticsWorkerNode` (1..N copias): los procesos conectados a RabbitMQ, con mensajes persistentes, confirmaciones del broker, ACK manual después del efecto, NACK a la DLQ y prefetch 1 en los workers.
- **Ejecución en 205m05:** `bash scripts/r7/run_r7_distributed_remote.sh <dir_dist> r7.properties <N_workers>`. El worker y el coordinador deben usar el **mismo `.properties`**.
- **Probado sin broker** (`DistributedFlowTest`): coordinador → JSON → worker → JSON → agregador, con resultados desordenados, uno repetido y uno de otro análisis. Escribe los mismos archivos, byte a byte, que el secuencial. **Falta probarlo contra un broker real.**
- **Limitaciones del prototipo:** un análisis a la vez por cola de resultados. El agregador guarda los parciales en memoria: si se cae, el análisis se relanza completo.
- Diseño: [`docs/r7/ANALYTICS_DESIGN.md`](../../docs/r7/ANALYTICS_DESIGN.md) §8–9.
