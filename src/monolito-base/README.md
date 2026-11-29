# monolito-base

Implementación monolítica de línea base: un único proceso, sin colas ni distribución de carga. El análisis del año histórico se ejecuta de forma secuencial.

**Estado:** base subida por Persona 3. Recepción HTTP de datagramas y punto de entrada de R7.

## Componentes (`src/main/java/co/edu/icesi/smartgrid/monolith/`)

| Clase | Qué hace |
|---|---|
| `MonolithMain` | Entrada. Sin argumentos: servidor HTTP con PostgreSQL. `memory`: el mismo servidor en memoria, solo para pruebas locales. `r7 <config>`: análisis histórico |
| `Datagram` | Valida y parsea la fila CSV de 7 campos |
| `ReadingRepository`, `JdbcReadingRepository`, `MemoryReadingRepository` | Persistencia de lecturas, idempotente por `X-Message-Id` |
| `cod/` | **Consola del COD** (punto 5 del enunciado), con MVC + Observer: `TopologyCatalog`, `GridState` (regla de estados), `CODModel` (modelo y sujeto Observer), `CODMonitoringObserver` (empuje por SSE filtrado por zona), `CODController`, `UserManagement` (operadores, asignación de circuitos, PBKDF2) y la vista `resources/cod/index.html` |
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

## Consola del COD (tiempo real por zona asignada)

- **Arranque:** se levanta con el monolito si existe `AMI_TOPOLOGY_DIR`, la carpeta con `circuitos.csv`, `transformadores.csv` y `medidores.csv` del dataset. En 205m05 es `~/ingesoft_iv_proyecto_final_datos/dataset_anual_completo`; no se copia al repositorio.
- **Acceso:** `http://127.0.0.1:8081/` (`AMI_COD_PORT`, `AMI_COD_BIND`).
- **Administrador inicial:** `admin` (o `AMI_COD_ADMIN_USER`), con la contraseña de `AMI_COD_ADMIN_PASSWORD`. Solo se crea si no hay usuarios; la contraseña nunca va en archivos.
- **Usuarios:** el administrador crea operadores y les asigna circuitos. Cada operador ve solo sus circuitos y transformadores (casos de uso *Assign Circuits and Zones to Operator* y *Restrict View to Assigned Zones and Circuits*). En modo JDBC se guardan en `cod_user` y `cod_assignment`; en modo `memory`, solo en memoria.
- **Regla de estados** (propuesta técnica acordada por el equipo):
  - El último evento de cada medidor fija su estado: `LAST_GASP` = corte de energía, `TAMPER_ALARM` = sospecha de fraude, `OVERLOAD` = sobrecarga, `VOLTAGE_SAG` = advertencia y `NORMAL` = normal.
  - El transformador toma el peor estado de su macromedidor y sus medidores.
  - El circuito toma el peor estado de sus transformadores.
- **Flujo:** cada datagrama persistido actualiza el `CODModel` en el mismo hilo síncrono del monolito. El modelo notifica al `CODMonitoringObserver`, que lo envía por SSE a cada consola conectada a ese circuito. Al arrancar, el estado se restaura desde `ami_state`.
- **Seguridad:** cookie de sesión `HttpOnly` y `SameSite=Strict`; las peticiones que cambian algo exigen la cabecera `X-COD`.
- **Pruebas:** `CODModelTest` y `CODControllerTest`, con una topología sintética en `src/test/resources/cod-topologia/`.

