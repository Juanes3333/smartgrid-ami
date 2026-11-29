# Guía para aplicar el CUC refinado en Visual Paradigm

Estado: guía de trabajo **sin ejecutar en Visual Paradigm**. Los nombres de menús y paneles pueden cambiar según la versión. El diagrama de referencia es `SmartGrid_CUC_Refinado.svg/.png`; el `.drawio` permite medir posiciones.

## 1. Preparación

1. Crea un proyecto nuevo o usa el `.vpp` del equipo.
2. `Diagram › New › Use Case Diagram`, nombre `SmartGrid-CUC-Refinado`. Activa la rejilla de 10 px y los conectores rectilíneos (*Connector style › Rectilinear*).
3. Si ya tienes el CUC anterior, duplícalo para conservar el original y aplica los cambios sobre la copia.

## 2. Orden recomendado

1. Dibuja el rectángulo del sistema `Smart Grid AMI System` (herramienta *System*, o un rectángulo con ese nombre).
2. Crea los 9 paquetes como *Subsystem* (o *Package*) dentro del sistema, con los nombres de la tabla 3. En el almacenamiento añade dos rectángulos internos: `Operational Storage (OperationalDataNode)` e `Historical Storage (HistoricalDataNode)`; son solo agrupaciones visuales.
3. Crea los actores fuera del sistema. Los dispositivos con estereotipo `device` (`Smart Meter`, `Macrometer`, `Field Terminal`). `User` se marca como abstracto (nombre en cursiva).
4. Crea los casos de uso dentro de su paquete, con el nombre exacto de la tabla 4. En el nombre no pongas etiquetas de requerimiento; añade la etiqueta Rn en la descripción o como texto auxiliar.
5. Declara los puntos de extensión en el caso base: *Specification › Extension Points*, uno por cada fila de la tabla 5.
6. Crea las generalizaciones de actores: cada rol (`COD Operator Engineer`, `Crew Dispatcher`, `System Administrator`, `Power Quality Engineer`) → `User` (flecha con triángulo hueco).
7. Dibuja las asociaciones actor–caso de la tabla 6.
8. Dibuja los `include`: de origen (caso base) a destino (incluido). Tabla 7.
9. Dibuja los `extend`: de origen (extensor) a destino (caso base). En cada uno elige el punto de extensión de la tabla 5 (*Specification › Extension Point*).
10. Revisa direcciones: ninguna flecha `include` sale de un caso incluido ni entra en un extensor; los `extend` terminan siempre en un caso con punto de extensión.
11. Si el diagrama se satura, crea una vista por subsistema copiando los mismos elementos; no elimines colaboraciones del global.
12. Exporta a PNG/SVG y compara con `SmartGrid_CUC_Refinado.png`.

La sesión válida es **precondición** de los casos de COD, administración, analítica y API: no dibujes `include` hacia `Log In`.

## 3. Paquetes y coordenadas

| Paquete | x | y | ancho | alto | Nodos del Deployment |
|---|---|---|---|---|---|
| Telemetry Intake and Event Processing | 270 | 150 | 900 | 810 | IngestionNode, MessageBrokerNode, OperationWorkerNode, NotificationNode |
| Field Reporting | 270 | 1050 | 610 | 350 | FieldTerminalSimNode |
| Operational and Historical Storage | 1330 | 150 | 1150 | 1730 | OperationalDataNode, HistoricalDataNode |
| COD Monitoring and Dispatch | 2640 | 150 | 760 | 910 | CODNode, NotificationNode, OperatorWorkstation |
| Administration | 2640 | 1110 | 760 | 300 | CODNode |
| External Query API | 2640 | 1460 | 760 | 340 | ExternalApiNode, ExternalClientNode |
| Access Control | 2640 | 1880 | 760 | 330 | CODNode |
| COD Identity Storage | 2640 | 2260 | 760 | 250 | CODNode (`OrganizationDB`) |
| Energy Analytics | 1330 | 1960 | 1150 | 600 | AnalyticsCoordinatorNode, AnalyticsWorkerNode |
| (sub-área) Operational Storage (OperationalDataNode) | 1350 | 190 | 1110 | 1430 | — |
| (sub-área) Historical Storage (HistoricalDataNode) | 1350 | 1650 | 1110 | 210 | — |

## 4. Inventario de actores y casos de uso

| ID | Actor | Tipo | x | y |
|---|---|---|---|---|
| SM | Smart Meter | dispositivo «device» | 110 | 330 |
| MM | Macrometer | dispositivo «device» | 110 | 520 |
| FT | Field Terminal | dispositivo «device» | 110 | 1150 |
| TEC | Field Technician | humano | 110 | 1300 |
| OPE | COD Operator Engineer | humano | 3600 | 300 |
| DIS | Crew Dispatcher | humano | 3600 | 780 |
| ADM | System Administrator | humano | 3600 | 1260 |
| EXT | External Consumer | humano | 3600 | 1620 |
| USER | User | abstracto | 3800 | 1440 |
| PQE | Power Quality Engineer | humano | 3600 | 2560 |

| ID | Caso de uso | Paquete | Req. | Centro (x, y) |
|---|---|---|---|---|
| I1 | `Receive AMI Datagram` | Telemetry Intake and Event Processing | R6 R12 | 400, 420 |
| I2 | `Extract Datagram Fields` | Telemetry Intake and Event Processing | R12 | 400, 270 |
| I4 | `Classify and Prioritize Event` | Telemetry Intake and Event Processing | R1 | 400, 570 |
| I8 | `Notify Operators of Event` | Telemetry Intake and Event Processing | R1 | 400, 720 |
| I5 | `Receive Field Crew Report` | Telemetry Intake and Event Processing | R1 | 400, 870 |
| I6 | `Update Network Operational State` | Telemetry Intake and Event Processing | R4 | 700, 420 |
| I6a | `Calculate Transformer State` | Telemetry Intake and Event Processing | R4 | 700, 270 |
| I6b | `Calculate Circuit State` | Telemetry Intake and Event Processing | R4 | 700, 570 |
| I7a | `Notify Transformer State Change` | Telemetry Intake and Event Processing | R4 | 1000, 270 |
| I7b | `Notify Circuit State Change` | Telemetry Intake and Event Processing | R4 | 1000, 570 |
| F3 | `Submit Crew Report` | Field Reporting | R1 | 400, 1150 |
| F1 | `Report Field Event` | Field Reporting | R1 | 400, 1300 |
| F2 | `Select Parameterized Event with Terminal Buttons` | Field Reporting | R1 R2 | 700, 1300 |
| ST3 | `Persist Transformer State` | Operational and Historical Storage | R4 R6 | 1500, 270 |
| ST1 | `Persist Telemetry Readings` | Operational and Historical Storage | R6 | 1500, 420 |
| ST4 | `Persist Circuit State` | Operational and Historical Storage | R4 R6 | 1500, 570 |
| ST2 | `Persist Classified Events` | Operational and Historical Storage | R1 R6 | 1500, 720 |
| ST5 | `Retrieve Current Operational State` | Operational and Historical Storage | R4 | 2300, 400 |
| ST7 | `Retrieve Network Location` | Operational and Historical Storage | R4 | 2300, 510 |
| ST8 | `Retrieve Operator Assignments` | Operational and Historical Storage | R8 R9 | 2300, 620 |
| ST10 | `Update Alert Status` | Operational and Historical Storage | R1 R15 | 2300, 800 |
| ST6 | `Retrieve Grid Topology` | Operational and Historical Storage | R7 R9 | 2300, 940 |
| ST9 | `Persist Operator Assignments` | Operational and Historical Storage | R8 | 2300, 1200 |
| ST11 | `Persist Network Location` | Operational and Historical Storage | R4 | 2300, 1320 |
| ST12 | `Retrieve Service Quality Indices` | Operational and Historical Storage | R14 | 2300, 1560 |
| ST13 | `Retrieve Historical Measurements` | Operational and Historical Storage | R6 R7 | 1470, 1745 |
| ST14 | `Persist Monthly Balance Results` | Operational and Historical Storage | R7 | 1720, 1745 |
| ST15 | `Retrieve Monthly Balance Results` | Operational and Historical Storage | R7 | 1970, 1745 |
| ST16 | `Retrieve Consumption History` | Operational and Historical Storage | R14 | 2330, 1745 |
| C10 | `Receive Event Notification` | COD Monitoring and Dispatch | R1 | 2790, 270 |
| C2 | `Show Transformer and Circuit State` | COD Monitoring and Dispatch | R4 | 2790, 400 |
| C3 | `Show Network Location` | COD Monitoring and Dispatch | R4 | 2790, 510 |
| C4 | `Restrict View to Assigned Zones` | COD Monitoring and Dispatch | R9 | 2790, 620 |
| C8 | `Dispatch Crew to Event` | COD Monitoring and Dispatch | R1 | 2790, 740 |
| C9 | `Register Event Normalization` | COD Monitoring and Dispatch | R1 | 2790, 860 |
| C7 | `Browse Network Hierarchy` | COD Monitoring and Dispatch | R9 | 2790, 980 |
| C5 | `Receive State Change Notification` | COD Monitoring and Dispatch | R4 | 3250, 270 |
| C1 | `Visualize Network State on Map` | COD Monitoring and Dispatch | R4 | 3250, 450 |
| C6 | `View Assigned Circuits and Meters` | COD Monitoring and Dispatch | R9 | 3250, 680 |
| A3 | `Assign Circuits and Zones to Operator` | Administration | R8 | 2790, 1200 |
| A5 | `Register Network Location` | Administration | R4 | 2790, 1320 |
| A2 | `Manage Users, Roles and Permissions` | Administration | R3 | 3250, 1200 |
| A4 | `Define Event Classification Rules` | Administration | R1 | 3250, 1320 |
| X1 | `Query Service Quality Indices` | External Query API | R14 | 2790, 1560 |
| X2 | `Query Consumption Profile History` | External Query API | R14 | 2790, 1745 |
| L3 | `Authenticate Credentials` | Access Control | R10 | 2790, 2040 |
| L1 | `Log In` | Access Control | R10 R15 | 3250, 2040 |
| L2 | `Log Out` | Access Control | R10 R15 | 3250, 2150 |
| ID2 | `Retrieve Identity Data` | COD Identity Storage | R3 R10 | 2790, 2380 |
| ID1 | `Persist Identity Data` | COD Identity Storage | R3 R10 | 3250, 2380 |
| E5 | `Compute Monthly Meter Consumption` | Energy Analytics | R7 | 1450, 2090 |
| E4 | `Estimate Monthly Balance and Non-Technical Losses` | Energy Analytics | R7 | 1720, 2090 |
| E3 | `Identify Critical Transformers and Circuits` | Energy Analytics | R7 | 1970, 2090 |
| E1 | `View Energy Balance and Losses` | Energy Analytics | R7 | 2260, 2100 |
| E6 | `Compute Monthly Macrometer Injection` | Energy Analytics | R7 | 1450, 2260 |
| E7 | `Compute Transformer Balance` | Energy Analytics | R7 | 1720, 2260 |
| E8 | `Compute Circuit Balance` | Energy Analytics | R7 | 1970, 2260 |
| E11 | `View Critical Elements Ranking` | Energy Analytics | R7 | 2260, 2280 |
| E9 | `Compute Non-Technical Loss Percentage` | Energy Analytics | R7 | 1720, 2430 |
| E10 | `Refresh Analytics with New Data` | Energy Analytics | R11 | 1450, 2430 |

## 5. Puntos de extensión

| Caso base | Punto de extensión | Caso extensor |
|---|---|---|
| `Receive AMI Datagram` | event code present | `Classify and Prioritize Event` |
| `Receive Field Crew Report` | operational event present | `Persist Classified Events` |
| `Classify and Prioritize Event` | priority requires attention | `Notify Operators of Event` |
| `Receive Field Crew Report` | priority requires attention | `Notify Operators of Event` |
| `Calculate Transformer State` | transformer state changed | `Notify Transformer State Change` |
| `Calculate Circuit State` | circuit state changed | `Notify Circuit State Change` |
| `Visualize Network State on Map` | state change received | `Receive State Change Notification` |
| `View Energy Balance and Losses` | ranking requested | `View Critical Elements Ranking` |

## 6. Asociaciones y generalizaciones

| Actor | Relación | Destino |
|---|---|---|
| Smart Meter | asociación | `Receive AMI Datagram` |
| Macrometer | asociación | `Receive AMI Datagram` |
| Field Terminal | asociación | `Submit Crew Report` |
| Field Technician | asociación | `Report Field Event` |
| COD Operator Engineer | asociación | `Visualize Network State on Map` |
| COD Operator Engineer | asociación | `View Assigned Circuits and Meters` |
| COD Operator Engineer | asociación | `Receive Event Notification` |
| Crew Dispatcher | asociación | `Visualize Network State on Map` |
| Crew Dispatcher | asociación | `Dispatch Crew to Event` |
| Crew Dispatcher | asociación | `Register Event Normalization` |
| Crew Dispatcher | asociación | `Receive Event Notification` |
| Power Quality Engineer | asociación | `View Energy Balance and Losses` |
| System Administrator | asociación | `Manage Users, Roles and Permissions` |
| System Administrator | asociación | `Assign Circuits and Zones to Operator` |
| System Administrator | asociación | `Define Event Classification Rules` |
| System Administrator | asociación | `Register Network Location` |
| External Consumer | asociación | `Query Service Quality Indices` |
| External Consumer | asociación | `Query Consumption Profile History` |
| User | asociación | `Log In` |
| User | asociación | `Log Out` |
| COD Operator Engineer | generalización | `User` |
| Crew Dispatcher | generalización | `User` |
| System Administrator | generalización | `User` |
| Power Quality Engineer | generalización | `User` |

## 7. Relaciones include

| Caso base | Caso incluido |
|---|---|
| `Receive AMI Datagram` | `Extract Datagram Fields` |
| `Receive AMI Datagram` | `Update Network Operational State` |
| `Receive AMI Datagram` | `Persist Telemetry Readings` |
| `Classify and Prioritize Event` | `Persist Classified Events` |
| `Update Network Operational State` | `Calculate Transformer State` |
| `Update Network Operational State` | `Calculate Circuit State` |
| `Calculate Transformer State` | `Persist Transformer State` |
| `Calculate Circuit State` | `Persist Circuit State` |
| `Notify Transformer State Change` | `Receive State Change Notification` |
| `Notify Circuit State Change` | `Receive State Change Notification` |
| `Notify Operators of Event` | `Receive Event Notification` |
| `Report Field Event` | `Select Parameterized Event with Terminal Buttons` |
| `Report Field Event` | `Submit Crew Report` |
| `Submit Crew Report` | `Receive Field Crew Report` |
| `Visualize Network State on Map` | `Show Transformer and Circuit State` |
| `Visualize Network State on Map` | `Show Network Location` |
| `Visualize Network State on Map` | `Restrict View to Assigned Zones` |
| `View Assigned Circuits and Meters` | `Restrict View to Assigned Zones` |
| `View Assigned Circuits and Meters` | `Browse Network Hierarchy` |
| `Show Transformer and Circuit State` | `Retrieve Current Operational State` |
| `Show Network Location` | `Retrieve Network Location` |
| `Restrict View to Assigned Zones` | `Retrieve Operator Assignments` |
| `Browse Network Hierarchy` | `Retrieve Grid Topology` |
| `Dispatch Crew to Event` | `Update Alert Status` |
| `Register Event Normalization` | `Update Alert Status` |
| `Assign Circuits and Zones to Operator` | `Persist Operator Assignments` |
| `Register Network Location` | `Persist Network Location` |
| `Manage Users, Roles and Permissions` | `Persist Identity Data` |
| `Query Service Quality Indices` | `Retrieve Service Quality Indices` |
| `Query Consumption Profile History` | `Retrieve Consumption History` |
| `Log In` | `Authenticate Credentials` |
| `Authenticate Credentials` | `Retrieve Identity Data` |
| `Refresh Analytics with New Data` | `Estimate Monthly Balance and Non-Technical Losses` |
| `Estimate Monthly Balance and Non-Technical Losses` | `Compute Transformer Balance` |
| `Estimate Monthly Balance and Non-Technical Losses` | `Compute Circuit Balance` |
| `Estimate Monthly Balance and Non-Technical Losses` | `Compute Non-Technical Loss Percentage` |
| `Estimate Monthly Balance and Non-Technical Losses` | `Identify Critical Transformers and Circuits` |
| `Estimate Monthly Balance and Non-Technical Losses` | `Persist Monthly Balance Results` |
| `Compute Transformer Balance` | `Compute Monthly Meter Consumption` |
| `Compute Transformer Balance` | `Compute Monthly Macrometer Injection` |
| `Compute Circuit Balance` | `Compute Transformer Balance` |
| `Compute Non-Technical Loss Percentage` | `Compute Transformer Balance` |
| `Compute Monthly Meter Consumption` | `Retrieve Historical Measurements` |
| `Compute Monthly Macrometer Injection` | `Retrieve Historical Measurements` |
| `Compute Circuit Balance` | `Retrieve Grid Topology` |
| `View Energy Balance and Losses` | `Retrieve Monthly Balance Results` |

## 8. Lista de comprobación

- [ ] El sistema `Smart Grid AMI System` contiene todos los casos y ningún actor.
- [ ] Cada actor aparece una sola vez (un solo `System Administrator`).
- [ ] Todos los casos del almacenamiento están en el paquete `Operational and Historical Storage`; los de identidad, en `COD Identity Storage`.
- [ ] Ningún `include` apunta a `Log In`.
- [ ] `Identify Critical Transformers and Circuits` está incluido por `Estimate Monthly Balance and Non-Technical Losses`; `View Critical Elements Ranking` lo extiende solo sobre `View Energy Balance and Losses`.
- [ ] Todas las flechas `extend` terminan en el caso base y llevan su punto de extensión.
- [ ] Los conectores son rectilíneos y ninguno atraviesa un caso ajeno.
