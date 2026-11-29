# analitica-r7: balance energético mensual y pérdidas no técnicas (Persona 2)

Núcleo del servicio analítico R7, reutilizable desde `src/monolito-base` y `src/arquitectura-distribuida`.
Java 17, sin dependencias de ejecución. Diseño y reglas en [`docs/r7/ANALYTICS_DESIGN.md`](../../docs/r7/ANALYTICS_DESIGN.md).

## Compilar y probar

```bash
cd src/analitica-r7
mvn test        # 38 pruebas con datos sintéticos
mvn package     # genera target/analitica-r7-0.1.0-SNAPSHOT.jar
```

## Ejecutar

1. Configuración real del dataset de 205m05: `config/r7-205m05.properties`. Plantilla comentada: `config/r7-analysis.example.properties`.
2. Probar primero una muestra con `readings.maxRows=1000000`.
3. Ejecutar (modo secuencial = monolito; `--partition=month` = misma lógica partida en tareas por mes, ejecutadas una tras otra):

```bash
java -Xmx4g -jar target/analitica-r7-0.1.0-SNAPSHOT.jar r7.properties
# en 205m05 (prioridad baja y registro de recursos):
bash scripts/r7/run_r7_remote.sh analitica-r7.jar r7.properties 4g
bash scripts/r7/run_r7_remote.sh analitica-r7.jar r7.properties 4g --partition=month
```

Salidas en `output.dir`: `transformer_monthly.csv`, `circuit_monthly.csv`, `transformer_summary.csv`,
`circuit_summary.csv`, `data_quality.txt` y `run_metadata.properties`.

## Estructura

| Paquete | Contenido |
|---|---|
| `domain` | `MeterReading`, semántica de energía, anomalías, reporte de calidad |
| `energy` | `MonthlyEnergyAggregator` (streaming → kWh por dispositivo y mes), `PartialEnergy` y `PartialEnergyMerger` (unión de particiones) |
| `balance` | `GridTopology`, `EnergyBalanceCalculator`, `CriticalityClassifier` |
| `io` | Lectura de CSV configurable (.csv/.gz, también por rango de bytes), `MonthOffsetIndex`, topología, escritura de resultados |
| `distributed` | Lógica de `EnergyAnalysisCoordinator`, `EnergyAnalysisWorker` y `ResultAggregator` del Deployment (sin transporte todavía) |
| `app` | `EnergyLossAnalysisService` (fachada Java), `AnalysisConfig`, `R7AnalysisRunner` (CLI y métricas) |

> Los fixtures de `src/test/resources/fixtures/synthetic` y los datos generados en las pruebas son **sintéticos**;
> los resultados oficiales del dataset están en `resultados/r7/`.
