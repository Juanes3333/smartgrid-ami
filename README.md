# Smart Grid AMI: proyecto final de Ingeniería de Software IV

Sistema de infraestructura de medición avanzada (AMI) para una red eléctrica inteligente. Hace dos cosas:

- **Tiempo real:** recibe los datagramas de medidores inteligentes, macromedidores y terminales de campo simulados, y muestra el estado de la red en la consola del COD.
- **Histórico (R7):** procesa un año de mediciones (44 GiB, 756 864 000 lecturas) para calcular el balance energético mensual y el porcentaje de pérdidas no técnicas por transformador y circuito, e identificar los críticos.

Se construyen dos implementaciones y se comparan experimentalmente: un **monolito de línea base** y una **arquitectura distribuida**.

## Equipo

| Rol | Responsabilidad | Integrante |
|---|---|---|
| Persona 1 | Arquitectura, drivers, QAW, patrones, decisiones y UML | Jhon Edwin Escudero |
| Persona 2 | Dataset, procesamiento histórico y analítica R7 (monolito y distribuido), consola del COD | Juan Esteban Restrepo |
| Persona 3 | Simulador, ingesta en tiempo real, integración y pruebas de carga | Freddy Alejandro Cifuentes |

## Estructura del repositorio

```
src/
  analitica-r7/              Núcleo analítico R7 (Java 17 + Maven), compartido por ambas implementaciones
  monolito-base/             Monolito: recepción HTTP de datagramas, PostgreSQL, consola del COD y análisis R7 secuencial
  arquitectura-distribuida/  Distribuido: topología RabbitMQ, corredor analítico R7 (coordinador, workers, agregador,
                             repositorio de balances y API), ingesta operativa (operational/) y contenedores (docker/)
  simulador-ami/             Simulador concurrente de dispositivos AMI
docs/
  arquitectura/              Deployment, casos de uso y decisiones arquitectónicas
  r7/                        Análisis del dataset, diseño analítico, formato de datos e integración de R7
  coordinacion/              Pendientes del equipo, bloqueos, preguntas y respuestas entre integrantes
  informe/                   Aportes al informe (capítulo 5: dataset, histórico, R7 y resultados)
resultados/r7/               Resultados y evidencia de las corridas en 205m05
scripts/r7/                  Ejecución en 205m05, series de mediciones, resumen y comparación con la referencia
```

## Estado

| Componente | Estado |
|---|---|
| Análisis del dataset | Terminado: [`docs/r7/DATASET_ANALYSIS.md`](docs/r7/DATASET_ANALYSIS.md) |
| Núcleo analítico R7 | Terminado, con 38 pruebas; coincide con la referencia del profesor en 960/960 filas |
| R7 en el monolito | `MonolithMain r7 <config>`: secuencial, un proceso, sin colas. Medido en 205m05 |
| R7 en el distribuido | Coordinator-Worker por mes sobre RabbitMQ, contenedores, balance en PostgreSQL y API HTTP. Medido en 205m05 con 1 y 2 workers |
| Consola del COD | En el monolito: mapa de Cali, estado por circuito y transformador en tiempo real, eventos, inicio de sesión y operadores con zona asignada |
| Tiempo real distribuido | Persona 3: `TelemetryGateway`, `DatagramValidator`, `MessageRouter`, `EventPublisher`, workers operativos con Strategy, persistencia e idempotencia (`src/arquitectura-distribuida/operational`, `docker/compose.operational.yml`, `scripts/operational/`). Falta validarlo en 205m05 |
| Simuladores | `sm-sim.jar`, `mm-sim.jar` y `ft-sim.jar`, cada uno con `TelemetrySender` y su `pending.journal` |

**Lo que falta y de quién depende:** [`docs/coordinacion/PENDIENTES_EQUIPO.md`](docs/coordinacion/PENDIENTES_EQUIPO.md).

## Resultados del análisis anual (R7)

Dataset: 756 864 000 lecturas de 720 dispositivos, una cada 30 s durante 2025. Son 640 medidores, 80 macromedidores, 80 transformadores y 4 circuitos.

- **Coincidencia con `balance_mensual_referencia.csv`:** 960/960 filas, con diferencia ≤ 0,01 pp. Todas las corridas (secuencial, partida por mes, monolito y distribuido) dan archivos **idénticos byte a byte**.
- **Transformadores con mayores pérdidas** (% anual): T-102 18,95 %, T-412 17,63 %, T-115 15,94 %, T-308 15,48 % y T-205 9,06 %. El resto está entre 3,0 % y 3,64 %.
- **Tiempos (monolito frente a distribuido):** ver [`docs/informe/SECCIONES_PERSONA2.md`](docs/informe/SECCIONES_PERSONA2.md) §5.4 y [`resultados/r7/`](resultados/r7).

## Reproducir

Todo se ejecuta en **205m05**, donde está el dataset (`~/ingesoft_iv_proyecto_final_datos/dataset_anual_completo`), desde la carpeta del equipo `~/proyecto_final_ingsoft_Restrepo_Escudero_Cifuentes`. Se accede por ZeroTier con `ssh swarch@10.147.20.65`.

### 1. Compilar (en cualquier equipo con Java 17 y Maven)

```bash
(cd src/analitica-r7 && mvn install)          # núcleo R7 + 38 pruebas
(cd src/monolito-base && mvn package)          # monolito + consola del COD (5 pruebas)
(cd src/arquitectura-distribuida && mvn package)  # energy-analysis-service.jar y energy-analysis-worker.jar (3 pruebas)
(cd src/simulador-ami && mvn package)
```

Se copian a 205m05: `analitica-r7-0.1.0-SNAPSHOT.jar` (como `analitica-r7-final.jar`), `monolito-base-0.1.0-SNAPSHOT.jar` (como `monolito-base.jar`) y, en la carpeta `dist2/`, `energy-analysis-service.jar`, `energy-analysis-worker.jar`, `docker/compose.r7.yml` y `config/rabbitmq-definitions.json`.

### 2. Análisis anual en el monolito

```bash
bash run_r7_remote.sh monolito-base.jar:analitica-r7-final.jar r7-205m05.properties 4g --monolith
```

Escribe en `output.dir` los 4 CSV de resultados, `data_quality.txt` y `run_metadata.properties` (tiempo, CPU, heap), con prioridad baja (`nice`/`ionice`) y `/usr/bin/time -v`.

### 3. Análisis anual en el distribuido

```bash
export AMI_RABBIT_USER=ami_r7 AMI_RABBIT_PASSWORD=<secreto> AMI_HISTDB_PASSWORD=<secreto>   # solo por entorno
DIST_DIR=dist2 bash r7_stack.sh up                                 # RabbitMQ + PostgreSQL (contenedores)
bash run_r7_distributed_remote.sh dist2 r7-205m05.properties 2     # servicio + 2 workers; POST /api/analyses
DIST_DIR=dist2 bash r7_stack.sh down
```

Prueba corta de punta a punta (un mes de muestra, compara con el secuencial): `bash smoke_r7_distribuido.sh dist2 <config> 2 analitica-r7-final.jar`.

### 4. Serie de mediciones (QAW-06)

`serie_intercalada.sh` alterna monolito y distribuido (`MODES="mono dist1 dist2 ..."`), espera a que el servidor esté descargado, registra la carga cada 30 s y marca cada corrida como limpia o contaminada. `summarize_qaw06.sh` arma las tablas.

### 5. Consola del COD (tiempo real)

```bash
export AMI_TOPOLOGY_DIR=~/ingesoft_iv_proyecto_final_datos/dataset_anual_completo AMI_COD_ADMIN_PASSWORD=<secreto>
export AMI_DB_PASSWORD=<secreto>                       # o 'memory' como argumento para pruebas sin base
java -cp monolito-base.jar:analitica-r7-final.jar co.edu.icesi.smartgrid.monolith.MonolithMain
```

Recibe datagramas en `http://127.0.0.1:8080/telemetry` y sirve la consola en `http://127.0.0.1:8081/`. Desde un portátil se abre con un túnel: `ssh -L 8081:127.0.0.1:8081 swarch@10.147.20.65` y luego `http://localhost:8081`. Para enviar datagramas: `java -cp simulador-ami-0.1.0-SNAPSHOT.jar co.edu.icesi.smartgrid.simulator.AmiSimulator http://127.0.0.1:8080/telemetry <rondas> <periodo_s> alarms`.

## Datos

El dataset anual está en la máquina 205m05 del laboratorio y **no se publica ni se copia** fuera de ella, por indicación del profesor. Este repositorio solo contiene:

- código;
- datos **sintéticos** de prueba;
- los resultados calculados y la evidencia de las corridas.

Las credenciales (RabbitMQ, PostgreSQL y el administrador de la consola) se pasan solo por variables de entorno; nunca se escriben en archivos.
