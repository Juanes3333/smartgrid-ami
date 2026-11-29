# monolito-base

Implementación monolítica de línea base: un único proceso, sin colas ni distribución de carga. El análisis del año histórico se ejecuta de forma secuencial.

**Estado:** base subida por Persona 3. Recepción HTTP de datagramas y punto de entrada de R7.

## Componentes (`src/main/java/co/edu/icesi/smartgrid/monolith/`)

| Clase | Qué hace |
|---|---|
| `MonolithMain` | Entrada. Sin argumentos: servidor HTTP con PostgreSQL. `memory`: el mismo servidor en memoria, solo para pruebas locales. `r7 <config>`: análisis histórico |
| `Datagram` | Valida y parsea la fila CSV de 7 campos |
| `ReadingRepository`, `JdbcReadingRepository`, `MemoryReadingRepository` | Persistencia de lecturas, idempotente por `X-Message-Id` |
| `R7Integration` | Llama de forma síncrona a `EnergyLossAnalysisService.run(...)` de [`src/analitica-r7`](../analitica-r7) |

Endpoints: `POST /telemetry` (`text/csv`, cabecera `X-Message-Id`), `GET /health` y `GET /metrics`.

## Compilar y ejecutar

```bash
(cd ../analitica-r7 && mvn install)   # el monolito depende del núcleo R7
mvn package
```

Variables: `AMI_DB_URL`, `AMI_DB_USER`, `AMI_DB_PASSWORD` (obligatoria en modo JDBC) y `AMI_HTTP_PORT` (8080 por defecto). Las credenciales no se suben al repositorio.

- **Análisis histórico (R7):** `MonolithMain r7 <config.properties>`. Cómo configurarlo: [`docs/r7/INTEGRACION_R7.md`](../../docs/r7/INTEGRACION_R7.md).
- **Salida de `r7`:** los mismos archivos que la CLI de R7 (los 4 CSV, `data_quality.txt` y `run_metadata.properties` con tiempos, CPU y heap) en el `output.dir` de la configuración. `run.entryPoint` indica que corrió dentro del monolito.
- **En 205m05:** `bash scripts/r7/run_r7_remote.sh monolito-base.jar:analitica-r7.jar r7.properties 4g --monolith`.
- **Pendiente (Persona 2):** medir 3 corridas en 205m05.
- **Línea base medida del análisis anual, secuencial y fuera del monolito:** mediana de 480,4 s en 205m05. Ver [`resultados/r7/qaw06_madrugada/`](../../resultados/r7/qaw06_madrugada).
- El modo `memory` no sirve como evidencia de persistencia ni de QAW.
