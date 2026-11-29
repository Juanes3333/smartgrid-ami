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
- **Pendiente (Persona 2):** escribir los CSV de salida y las métricas desde `r7`, y medir 3 corridas en 205m05.
- **Línea base medida del análisis anual, secuencial y fuera del monolito:** mediana de 480,4 s en 205m05. Ver [`resultados/r7/qaw06_madrugada/`](../../resultados/r7/qaw06_madrugada).
- El modo `memory` no sirve como evidencia de persistencia ni de QAW.
