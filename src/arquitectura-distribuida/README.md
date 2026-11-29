# arquitectura-distribuida

Implementación distribuida refinada según el Deployment de [`docs/arquitectura/deployment/`](../../docs/arquitectura/deployment).

**Estado:** estructura base y topología de Persona 3; corredor analítico R7 (Persona 2) implementado y probado en 205m05.

- **`config/rabbitmq-definitions.json`:** exchange `AMIExchange` (direct, durable), seis colas durables con DLQ y sus routing keys. Importarlo solo en un broker o vhost de pruebas autorizado.
- **`BrokerTopology`:** nombres compartidos de exchange, colas y routing keys.
- **Paquete `analytics`:** `AnalysisTask` (tarea JSON propuesta), `AnalysisStatus` y `AnalysisCoordinatorPort` (inicio y consulta de un análisis; lo implementa `AnalysisJobService`).
- **Dependencias:** `analitica-r7`, `com.rabbitmq:amqp-client` 5.22.0, Jackson 2.18.3 y el driver de PostgreSQL 42.7.5. Probadas en 205m05 con RabbitMQ 3.13 y PostgreSQL 16.
- **Configuración prevista:** `AMI_RABBIT_HOST`, `AMI_RABBIT_PORT`, `AMI_RABBIT_USER`, `AMI_RABBIT_PASSWORD` y `AMI_RABBIT_VHOST`. Las credenciales no se suben al repositorio.

Compilar: `(cd ../analitica-r7 && mvn install) && mvn package`.

**Histórico (R7):** patrón Coordinator-Worker con particiones por mes.
- La lógica del coordinador, del worker y del agregador ya está implementada y validada en [`src/analitica-r7`](../analitica-r7), paquete `distributed`.
- **Correspondencia con el Deployment (Persona 2):**

| Deployment | Implementación |
|---|---|
| `AnalyticsCoordinatorNode` → `energy-analysis-service.jar` | `AnalyticsCoordinatorNode` (`serve` / `run`): `EnergyAnalysisCoordinator`, `ResultAggregator`, `MonthlyBalanceRepository` y `EnergyReportService` |
| `IAnalisysJob` ("Request Energy Analysis") | `AnalysisJobService` (`AnalysisCoordinatorPort`): `POST /api/analyses {"year":2025}` → 202; `GET /api/analyses/{id}` y `/{id}/results` |
| `IBalanceQuery` (`EnergyReportService`) | `GET /api/balances?level=TRANSFORMER|CIRCUIT&month=...` y `GET /api/ranking?level=...&criticalOnly=true` |
| `MonthlyBalanceRepository` → `HistoricalDataNode` (`monthly_balance`) | `JdbcMonthlyBalanceRepository` (PostgreSQL 16: esquema `monthly_balance`, tablas `analysis`, `balance` y `entity_summary`) |
| `AnalyticsWorkerNode [1..N]` → `energy-analysis-worker.jar` | `AnalyticsWorkerNode`: compiten por `AnalyticsTaskQueue` con prefetch 1, ACK tras publicar el resultado con confirmación, NACK a la DLQ |
| `MessageBrokerNode` + `rabbitmq-definitions.json` | RabbitMQ 3.13 con la topología de `config/rabbitmq-definitions.json` |
| Contenedores en el prototipo, presupuesto igual con 1 y N workers (DP-11) | `docker/compose.r7.yml`. Los workers reparten un total de 2 CPU y 4 GB (provisional, hasta que se fije DP-11) |

- **JSON de tarea y resultado:** `AnalysisMessages`. `quality` va como `{"counts": {...}, "samples": {...}}`. El worker y el coordinador deben usar el **mismo `.properties`**.
- **Lectura del histórico:** los workers leen el CSV directo en 205m05, según el acuerdo del 2026-11-28. No usan `HistoricalDataLoader` ni `historical_readings`: el CSV se monta de solo lectura en los contenedores.
- **En 205m05:**
  - Infraestructura: `DIST_DIR=<dir> bash scripts/r7/r7_stack.sh up|down`.
  - Una corrida: `bash scripts/r7/run_r7_distributed_remote.sh <dir> r7.properties <N>`.
  - Prueba de punta a punta: `bash scripts/r7/smoke_r7_distribuido.sh <dir> r7.properties <N> <jar_r7>`.
  - `<dir>` contiene los dos jars, `compose.r7.yml` y `rabbitmq-definitions.json`.
  - Las credenciales van solo por variables de entorno (`AMI_RABBIT_*` y `AMI_HISTDB_PASSWORD`). Si no se dan, se generan al azar por sesión y la BD vive lo que dura el stack.
- **Pruebas:**
  - Sin broker (`DistributedFlowTest` y `EnergyReportApiTest`): el flujo por JSON da los mismos archivos, byte a byte, que el secuencial, y la API responde 200, 400, 404 y 409.
  - En 205m05, el 2026-11-29, prueba de punta a punta con contenedores, RabbitMQ y PostgreSQL, 2 workers, enero y 2,1 M de filas: la solicitud por HTTP llegó a `COMPLETED`, guardó 80 + 4 balances y 84 filas de ranking en `monthly_balance`, y los 5 archivos son idénticos a los del secuencial.
- **Limitaciones del prototipo:**
  - Un análisis a la vez por cola de resultados.
  - El agregador guarda los parciales en memoria: si se cae, el análisis se relanza completo.
  - La autorización de clientes externos le corresponde a `ExternalQueryProxy` y al COD; este servicio solo escucha en la red del prototipo (puerto publicado en 127.0.0.1).
- Diseño: [`docs/r7/ANALYTICS_DESIGN.md`](../../docs/r7/ANALYTICS_DESIGN.md) §8–9.
