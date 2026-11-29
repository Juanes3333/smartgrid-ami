# Smart Grid AMI: proyecto final de Ingeniería de Software IV

Sistema de infraestructura de medición avanzada (AMI) para una red eléctrica inteligente. Hace dos cosas:

- **Tiempo real:** recibe los datagramas de medidores inteligentes y macromedidores simulados.
- **Histórico (R7):** procesa un año de mediciones (47 GB) para calcular el balance energético mensual y las pérdidas no técnicas por transformador y circuito, e identificar los críticos.

Se construyen dos implementaciones y se comparan experimentalmente: un **monolito de línea base** y una **arquitectura distribuida**.

## Equipo

| Rol | Responsabilidad | Integrante |
|---|---|---|
| Persona 1 | Arquitectura, patrones, decisiones y UML | *pendiente* |
| Persona 2 | Backend de datos, procesamiento histórico y analítica R7 | *pendiente* |
| Persona 3 | Simulador, ingesta en tiempo real, integración y pruebas de carga | *pendiente* |

## Estructura del repositorio

```
src/
  analitica-r7/              Núcleo analítico R7 (Java 17 + Maven), compartido por ambas implementaciones
  monolito-base/             Implementación monolítica (base: recepción HTTP y entrada de R7)
  arquitectura-distribuida/  Implementación distribuida (estructura base y topología RabbitMQ)
  simulador-ami/             Simulador de dispositivos AMI (primera versión)
docs/
  arquitectura/              Deployment, casos de uso y decisiones arquitectónicas (Persona 1, borrador)
  r7/                        Análisis del dataset, diseño analítico, formato de datos e integración de R7
  coordinacion/              Pendientes del equipo, bloqueos, preguntas y respuestas entre integrantes
  informe/                   Aportes al informe del equipo (Persona 2: capítulo 5, dataset, histórico y R7)
resultados/r7/               Resultados reales del análisis anual ejecutado en 205m05
scripts/r7/                  Inspección del dataset, ejecución en el servidor, serie QAW-06 y comparación con la referencia
```

## Estado

| Componente | Estado |
|---|---|
| Análisis del dataset | Terminado: [`docs/r7/DATASET_ANALYSIS.md`](docs/r7/DATASET_ANALYSIS.md) |
| Núcleo analítico R7 | Terminado, con 38 pruebas: [`src/analitica-r7`](src/analitica-r7) |
| Análisis anual secuencial (monolito) | Ejecutado y validado: [`resultados/r7/anual_2025`](resultados/r7/anual_2025) |
| Histórico partido por mes (lógica del distribuido) | Implementado y validado: [`resultados/r7/anual_2025_por_mes`](resultados/r7/anual_2025_por_mes). Falta el transporte por RabbitMQ |
| Deployment distribuido | Borrador: [`docs/arquitectura/deployment`](docs/arquitectura/deployment) |
| Monolito y simulador | Primera versión de Persona 3: [`src/monolito-base`](src/monolito-base), [`src/simulador-ami`](src/simulador-ami). Falta medir R7 dentro del monolito |
| Distribuido | Estructura base y topología RabbitMQ: [`src/arquitectura-distribuida`](src/arquitectura-distribuida). Faltan los adaptadores |

**Lo que falta y de quién depende:** [`docs/coordinacion/PENDIENTES_EQUIPO.md`](docs/coordinacion/PENDIENTES_EQUIPO.md).

## Resultados del análisis anual (R7)

Dataset: 756 864 000 lecturas de 720 dispositivos, una cada 30 s durante 2025. Son 640 medidores, 80 macromedidores, 80 transformadores y 4 circuitos.

| Métrica (205m05, Java 17, un proceso) | Secuencial | Partido por mes (12 tareas en secuencia) |
|---|---|---|
| Tiempo total | 7 min 42 s | 7 min 46 s |
| Memoria | heap pico 328 MB | heap pico 331 MB |
| Coincidencia con `balance_mensual_referencia.csv` | 960/960 filas, ≤ 0,01 pp | Idéntico byte a byte al secuencial |

**Transformadores con mayores pérdidas** (% anual): T-102 18,95 %, T-412 17,63 %, T-115 15,94 %, T-308 15,48 % y T-205 9,06 %. El resto está entre 3,0 % y 3,64 %. Su % anual es menor que el mensual (17–25 %) porque el fraude empieza a mitad de año. El umbral oficial de criticidad sigue pendiente de decisión del equipo o del profesor.

## Ejecutar el análisis R7

```bash
cd src/analitica-r7
mvn test
mvn package
java -Xmx4g -jar target/analitica-r7-0.1.0-SNAPSHOT.jar config/r7-205m05.properties                     # secuencial
java -Xmx4g -jar target/analitica-r7-0.1.0-SNAPSHOT.jar config/r7-205m05.properties --partition=month   # por mes
```

En 205m05, con prioridad baja y registro de recursos, usa [`scripts/r7/run_r7_remote.sh`](scripts/r7/run_r7_remote.sh). Para las 3 corridas de QAW-06: [`scripts/r7/run_qaw06_series.sh`](scripts/r7/run_qaw06_series.sh), que espera a que el servidor esté descargado, y [`scripts/r7/summarize_qaw06.sh`](scripts/r7/summarize_qaw06.sh), que resume la serie.

## Datos

El dataset anual está en la máquina 205m05 del laboratorio y **no se publica ni se copia** fuera de ella, por indicación del profesor. Este repositorio solo contiene:

- código;
- datos **sintéticos** de prueba;
- los resultados calculados.
