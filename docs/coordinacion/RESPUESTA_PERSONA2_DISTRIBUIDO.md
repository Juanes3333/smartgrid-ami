# Persona 2 → Persona 1 y Persona 3: histórico distribuido (R7)

Fecha: 2026-11-28. Responde a `RESPUESTAS_PERSONA1_A_PERSONA2_R7.md` (Persona 1) y a las
respuestas de Persona 3 del mismo día.

## 1. Decisión DP-06 (mía): partición **por mes**
- **Por qué:**
  - El CSV está ordenado mes → dispositivo → tiempo, así que cada mes es un tramo contiguo de unos 4 GB.
  - El coordinador encuentra cada tramo por búsqueda binaria, y cada worker lee solo el suyo.
  - Partir por grupo de transformadores obligaría a cada worker a recorrer los 47 GB.
- **Frontera entre meses:**
  - Cada worker devuelve la primera y la última lectura de cada dispositivo.
  - `ResultAggregator` calcula el intervalo que cruza el cambio de mes con las mismas reglas del secuencial.
- **Resultado:** idéntico al monolito. Lo verifica `PartitionedByMonthTest` y la corrida del año real (§4).
- **Tareas:** 12 tareas, una por mes. Con N workers (`[1..*]`, lo fija Persona 3 según los recursos), la carga se reparte sola por la cola (Competing Consumers).
- **Para Persona 1:** el diagrama no cambia de estructura, solo el criterio de las tareas. Puedes registrar DP-06 como decidida.

## 2. Contradicción B9: ¿CSV o PostgreSQL?

> **Decisión (Persona 1, confirmada por Alejo, 2026-11-28):** el prototipo lee el CSV directo, con los workers y el dataset en 205m05. PostgreSQL queda como arquitectura objetivo. Ver `RESPUESTAS_PERSONA1_A_PERSONA2_R7.md`, "Segunda ronda".
- **Persona 3:** "CSV original inicialmente".
- **Deployment de Persona 1:** los workers leen de `HistoricalDataNode` (PostgreSQL) vía `IHistoricalRead`.

**Recomendación de Persona 2:** leer el CSV directo en 205m05 por rangos de bytes. Ya está implementado y medido.
- Cargar 756 M filas a PostgreSQL tiene un costo de carga y de disco que **nadie ha medido**.
- El dataset no puede salir de 205m05, así que la base también tendría que estar ahí.

Si el equipo elige CSV:
- Persona 1 actualiza el Deployment: los workers corren en 205m05 y leen el CSV, sin `HistoricalDataNode` para el cálculo. Esto también resuelve P1.
- `IHistoricalRead` pasa a ser la lectura del rango del mes.

Si se elige PostgreSQL, solo cambia cómo el worker obtiene las filas de su mes. La unión y el cálculo no cambian.

## 3. Para Persona 3: propuesta de mensajes JSON (PROVISIONAL, pendiente de tu aprobación)
Es solo una base para discutir. Los nombres de cola salen del diagrama de Persona 1.

**Tarea**, en `AnalyticsTaskQueue`:
```json
{"analysisId": "2026-11-28T14:00:00Z-anual", "taskId": "2025-03@telemetria_ami_piloto.csv",
 "month": "2025-03", "file": "/home/swarch/ingesoft_iv_proyecto_final_datos/dataset_anual_completo/telemetria_ami_piloto.csv",
 "startByte": 7587250948, "endByte": 11589233930}
```

**Resultado**, en `AnalyticsResultQueue`. Pesa unos 110 KB, con 720 dispositivos:
```json
{"analysisId": "...", "taskId": "2025-03@telemetria_ami_piloto.csv", "month": "2025-03",
 "rowsRead": 64281600, "bytesRead": 4001982982, "elapsedMs": 39600, "acceptedReadings": 64281600,
 "devices": {"SM-0001": {"firstTs": "2025-03-01T00:00:00Z", "firstValue": 5801.12,
                         "lastTs": "2025-03-31T23:59:30Z", "lastValue": 6120.40, "readings": 89280,
                         "monthly": {"2025-03": 319.25}}},
 "quality": {"LONG_GAP": 0, "COUNTER_DECREASE": 0}}
```
- **Los números del ejemplo son ilustrativos.** Los offsets reales los calcula el coordinador.
- **Precisión:** los valores en kWh van como número JSON con precisión completa de `double`, para que el resultado sea igual al del monolito.
- **Idempotencia:** el agregador ignora un `taskId` repetido (P04). Los ACK y la DLQ son del adaptador RabbitMQ.

**Necesito que me confirmes:**
1. El esquema, o tus cambios.
2. Los nombres de exchange y cola.
3. Cómo se dispara un análisis (`analysisId`) y cómo se consulta su estado.
4. El host y la versión de RabbitMQ.
5. La librería cliente: `com.rabbitmq:amqp-client` y la de JSON.

## 4. Corrida del año real partida por mes (205m05)
- **Partir no cambia el resultado.** Las 12 tareas por mes, unidas por el agregador, dan resultados **idénticos byte a byte** a los de la corrida secuencial. Frente a la referencia del profesor: 960/960 filas con diferencia ≤ 0,01 pp.
- **Cada tarea tarda entre 35 y 43 s** y lee unos 4 GB. Ejecutadas una tras otra en un solo proceso suman 7 min 46 s; la secuencial tarda 7 min 42 s.
- **El tiempo con varios workers en paralelo todavía no está medido.** Esta corrida no es una medición del distribuido.
- Evidencia: `resultados/r7/anual_2025_por_mes/` y `docs/r7/ANALYTICS_DESIGN.md` §8–9.
