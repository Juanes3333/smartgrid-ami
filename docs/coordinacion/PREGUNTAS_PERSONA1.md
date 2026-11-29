# Preguntas de Persona 2 (R7) para Persona 1 (arquitectura y diagramas)

Fecha: 2026-11-28

El análisis R7 ya funciona como proceso secuencial: 7 min 42 s por el año completo en 205m05, validado contra el
balance de referencia del profesor. Para integrarlo en el **distribuido** sin inventar la arquitectura, necesito
que los diagramas respondan estas preguntas. Basta una respuesta corta o un borrador del diagrama.

Junto a cada pregunta va el dato del dataset que conviene tener en cuenta y lo que yo haría si no llega
respuesta. **Eso es solo una propuesta provisional y no la implemento sin tu confirmación.**

---

## Prioridad 1: bloquean el distribuido

### P1. ¿En qué nodo del Deployment corre el análisis histórico?
- **Restricción del profesor:** los 47 GB no se pueden copiar fuera de 205m05. El componente que lee el dataset tiene que ejecutarse en 205m05 o leerlo desde ahí.
- ¿Hay otras máquinas en el Deployment, por ejemplo los computadores del equipo por ZeroTier? ¿Qué componentes van en cada una?

### P2. ¿El procesamiento del año se reparte entre varios procesos o nodos, o lo hace un solo proceso?
Si se reparte, necesito saber:
- **¿Por qué criterio se parte?** Por mes, por circuito, por transformador o por rangos del archivo.
- **¿Cuántos workers hay y en qué nodos?**
- **¿Quién une los resultados parciales?**

Datos útiles para decidir:
- El CSV está ordenado **mes → dispositivo → tiempo**. Partir por mes sale natural: cada worker lee solo su tramo del archivo.
- Partir por circuito o por transformador obliga a cada worker a recorrer el archivo completo, o a filtrarlo antes.
- La máquina tiene 8 núcleos y 31 GiB, pero es compartida con Nexus y Jenkins. El disco puede ser el cuello de botella.
- **Impacto en mi código:** hoy no existe la operación que une resultados parciales. La escribo cuando sepa el criterio de partición. También hay que tratar la lectura que cae justo en la frontera entre dos partes.

### P3. ¿Qué patrón o estilo se aplica al histórico en el distribuido?
- Opciones posibles: Master-Worker, Pipes & Filters, un esquema tipo MapReduce, Broker u otro.
- Necesito el nombre y qué componente cumple cada rol. Así el código corresponde de forma comprobable al diagrama, que es lo que evalúa la rúbrica.

### P4. ¿Cómo se pide el análisis y cómo se entrega el resultado?
- **Síncrono:** se llama y se espera el resultado.
- **Asíncrono:** se envía un trabajo y luego se consulta su estado, o se recibe un aviso al terminar.
- Dato: el año tarda unos 8 min en un solo proceso, más que el timeout típico de una llamada RPC.
- Esto lo cerramos junto con Persona 3: el contrato y la interfaz Slice son suyos.

---

## Prioridad 2: definen piezas de la integración

### P5. ¿El análisis lee el CSV directamente o pasa por un componente de datos?
- Puede ser un Repository, una base de datos o un servicio de datos.
- Si existe, ¿cómo se llama en el diagrama de componentes? ¿Se carga ahí el año completo?
- **Hoy:** el análisis lee el CSV directamente en una sola pasada. Si hay base de datos, cambia el lector, pero no el cálculo.

### P6. ¿Las lecturas en tiempo real del simulador entran al análisis R7?
- ¿O R7 analiza solo el año histórico?
- Define si el análisis tiene que leer también lo que guarda la ingesta.

### P7. En el diagrama de componentes, ¿cómo se llama el componente analítico y qué interfaces tiene?
- ¿Qué interfaces **ofrece** (pedir análisis, consultar ranking) y cuáles **requiere** (datos, topología)?
- ¿Quién consume los resultados: el dashboard, el módulo de alertas, un archivo de informe?

### P8. ¿Quién detecta y notifica los transformadores y circuitos críticos?
- ¿El mismo componente R7 o un componente de alertas, por ejemplo con Observer?
- **Hoy:** R7 calcula el ranking y un indicador `critical` configurable. El umbral sigue pendiente del equipo o del profesor (ver B4).

### P9. ¿El código de cálculo es un solo módulo compartido por las dos implementaciones?
- **Hoy** está en `src/analitica-r7/` y lo usarían el monolito y el distribuido. El PDF exige `src/monolito-base/`, `src/arquitectura-distribuida/` y `src/simulador-ami/`.
- ¿El diagrama lo muestra como un artefacto común? ¿O prefieres que cada implementación tenga su copia dentro de su carpeta?

---

## Prioridad 3: monolito y experimento

### P10. Monolito: ¿es un único nodo con todos los componentes, R7 incluido, y corre en 205m05?
- El PDF exige que sea un proceso centralizado, sin colas ni distribución, y que analice el año de forma secuencial. Así está implementado.
- Solo confirma el nodo y el nombre del componente en tu diagrama del monolito.

### P11. ¿Qué escenarios QAW involucran el procesamiento histórico y cuál es la medida de respuesta?
- Por ejemplo: "procesar el año en menos de X minutos" o "no degradar la ingesta en tiempo real mientras corre el histórico".
- Esto define **qué mido** para comparar monolito y distribuido. Hoy registro tiempo total, CPU, memoria pico, RSS, filas por segundo y bytes leídos. Si falta otra métrica, la agrego.

### P12. ¿Hay alguna táctica de disponibilidad o tolerancia a fallos para el histórico?
- Por ejemplo, ¿qué pasa si un worker se cae a mitad del año?
- Si no está en los drivers, no la implemento.

---

## Qué hago con cada respuesta
| Respuestas | Siguiente paso de Persona 2 |
|---|---|
| P1, P2, P3 | Implemento la partición, los workers y la unión de resultados parciales según el patrón. Pruebo que el resultado sea idéntico al del monolito (960/960 filas) |
| P4, P7 | Con el contrato de Persona 3, expongo el servicio por Ice o por el mecanismo acordado |
| P5, P6 | Ajusto o reemplazo el lector del CSV |
| P8 | Conecto la salida de críticos al componente de alertas |
| P9, P10 | Muevo o empaqueto el módulo en las carpetas oficiales |
| P11, P12 | Ajusto las métricas y las corridas comparativas en 205m05 |

**Lo más urgente son P1 a P4.** Sin ellas no puedo empezar el histórico distribuido. Todo lo demás se adapta sin
rehacer el cálculo.
