# Preguntas de Persona 2 a Persona 3 (2026-11-25) y sus respuestas (2026-11-28)

## Respuestas de Persona 3 (2026-11-28)

| # | Tema | Respuesta |
|---|---|---|
| 1 | Invocación de R7 | Directamente desde Java mediante `EnergyLossAnalysisService`, de forma síncrona en el monolito |
| 2 | Repositorio histórico | CSV original inicialmente, sujeto a confirmar el almacenamiento histórico del Deployment |
| 3 | Tecnología | Java 17 y Maven |
| 4 | Comunicación distribuida | RabbitMQ, con solicitudes y resultados analíticos mediante mensajes JSON |
| 5 | ZeroC Ice | No se utilizaría según la propuesta actual de Deployment |
| 6 | Publicación de resultados | El servicio analítico publica resultados y el dashboard los consulta |
| 7 | Datagramas R12 | Los siete campos con los nombres originales del dataset |
| 8 | Datos históricos y tiempo real | Mantenerlos separados para garantizar la reproducibilidad experimental |
| 9 | Pruebas en 205m05 | Coordinar cuando ambas implementaciones estén funcionando |

Lo que sigue abierto quedó en `docs/coordinacion/PENDIENTES_EQUIPO.md`.

## Preguntas originales

No voy a definir ninguna interfaz compartida por mi cuenta. Para integrar R7 en el monolito y en el
distribuido necesito estas respuestas, aunque sean provisionales:

## Monolito (`src/monolito-base/`)
1. **¿Dónde y cómo se invoca el análisis anual?** ¿Un comando de consola, un endpoint, un botón del
   dashboard? ¿En qué clase o paquete lo integro?
2. **¿El monolito lee el CSV histórico o una base de datos?** El PDF dice "cargar/consultar este
   repositorio histórico". Si hay BD (¿cuál?), ¿se carga ahí el año completo o se lee el CSV directo?
3. **¿Qué tecnología y build usa el monolito?** (versión de Java, Maven/Gradle, estructura de carpetas)

## Distribuido (`src/arquitectura-distribuida/`)
4. **Contrato para solicitar el análisis:** operación, parámetros (¿año? ¿mes? ¿transformador?),
   formato de respuesta y de errores. ¿Ice (RPC síncrono o asíncrono), cola, otra cosa?
5. **Versión de ZeroC Ice** y cómo generan el código Slice (plugin Maven/Gradle o `slice2java` manual).
6. **¿Quién publica los resultados?** ¿El dashboard consulta el ranking? ¿Las alertas de transformador
   crítico van por Observer o por otro canal?

## Datos en tiempo real
7. ¿El simulador va a emitir **exactamente** el esquema de `docs/r7/FORMATO_DATASET_AMI.md` (nombres en
   español del dataset) o el de R12 del PDF (`voltage_rms`, `active_power`, `cumulative_kwh`, `event_code`)?
   Lo importante es acordar uno solo.
8. ¿Las lecturas en tiempo real se suman a la base de datos que luego analiza R7, o el análisis R7 es
   solo sobre el año histórico?

## Coordinación
9. ¿Cuándo hacemos las pruebas de rendimiento en 205m05? La máquina es compartida (también corre
   Nexus y Jenkins). Una corrida anual mía ocupa 1 núcleo durante unos 8 min y lee 47 GB del disco.

Con las respuestas 1–3 integro el monolito el mismo día; con las respuestas 4–6, el distribuido.
