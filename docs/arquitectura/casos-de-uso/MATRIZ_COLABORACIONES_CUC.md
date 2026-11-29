# Matriz de colaboraciones del CUC refinado

Estado: **propuesta de diseño**, sin validar con el cliente ni el equipo. Fuente: `fuentes/cuc2_modelo.py`.

Cada fila es una relación UML entre **casos de uso específicos** de subsistemas distintos. Dirección: `include` va del caso base al incluido; `extend` va del caso que extiende al caso base. Los requerimientos son los de cada extremo.

## 1. Colaboraciones entre subsistemas (26)

| # | Subsistema origen | Caso de uso origen | Relación UML | Caso de uso destino | Subsistema destino | Req. | Justificación |
|---|---|---|---|---|---|---|---|
| 1 | Telemetry Intake and Event Processing | `Receive AMI Datagram` | «include» | `Persist Telemetry Readings` | Operational and Historical Storage | R6 R12 | Toda lectura de telemetría recibida debe quedar persistida (R6). En el Deployment la escribe `OperationalPersistenceService` tras la publicación confirmada y antes del ACK. |
| 2 | Telemetry Intake and Event Processing | `Classify and Prioritize Event` | «include» | `Persist Classified Events` | Operational and Historical Storage | R1 R6 | Un evento clasificado y priorizado siempre se guarda con su categoría, prioridad y estado (R1, R6). |
| 3 | Operational and Historical Storage | `Persist Classified Events` | «extend» [operational event present] | `Receive Field Crew Report` | Telemetry Intake and Event Processing | R1 R6 | Condicional: solo si el reporte de campo trae un evento operativo (ya parametrizado con categoría y prioridad) se persiste como evento. El reporte de campo no pasa por clasificación porque el Parcial (R1) lo define parametrizado. |
| 4 | Telemetry Intake and Event Processing | `Calculate Transformer State` | «include» | `Persist Transformer State` | Operational and Historical Storage | R4 R6 | Calcular el estado del transformador implica guardarlo con versión, para controlar estados fuera de orden. |
| 5 | Telemetry Intake and Event Processing | `Calculate Circuit State` | «include» | `Persist Circuit State` | Operational and Historical Storage | R4 R6 | Igual que el anterior para el circuito. |
| 6 | Telemetry Intake and Event Processing | `Notify Transformer State Change` | «include» | `Receive State Change Notification` | COD Monitoring and Dispatch | R4 | Notificar un cambio solo se completa cuando COD lo recibe. Es obligatorio dentro de la notificación, aunque la notificación misma sea condicional (extend sobre el cálculo). Alternativa descartada: dejarlo como flujo de datos sin relación UML (ver DP-C6). |
| 7 | Telemetry Intake and Event Processing | `Notify Circuit State Change` | «include» | `Receive State Change Notification` | COD Monitoring and Dispatch | R4 | Igual que el anterior para el circuito. |
| 8 | Telemetry Intake and Event Processing | `Notify Operators of Event` | «include» | `Receive Event Notification` | COD Monitoring and Dispatch | R1 | Notificar a los operadores implica que el COD reciba la notificación del evento (R1). |
| 9 | Field Reporting | `Submit Crew Report` | «include» | `Receive Field Crew Report` | Telemetry Intake and Event Processing | R1 | Enviar el reporte implica que el Gateway lo reciba; son los dos lados del mismo intercambio. |
| 10 | COD Monitoring and Dispatch | `Show Transformer and Circuit State` | «include» | `Retrieve Current Operational State` | Operational and Historical Storage | R4 | Mostrar el estado en el mapa (R4) requiere leer el estado operativo vigente. |
| 11 | COD Monitoring and Dispatch | `Show Network Location` | «include» | `Retrieve Network Location` | Operational and Historical Storage | R4 | Mostrar ubicaciones (R4) requiere la ubicación georreferenciada guardada. |
| 12 | COD Monitoring and Dispatch | `Restrict View to Assigned Zones` | «include» | `Retrieve Operator Assignments` | Operational and Historical Storage | R8 R9 | Limitar la vista (R9) requiere conocer las zonas y circuitos asignados al operador. |
| 13 | COD Monitoring and Dispatch | `Browse Network Hierarchy` | «include» | `Retrieve Grid Topology` | Operational and Historical Storage | R7 R9 | Navegar la jerarquía circuito→transformador→medidor (R9) requiere el catálogo de red. |
| 14 | COD Monitoring and Dispatch | `Dispatch Crew to Event` | «include» | `Update Alert Status` | Operational and Historical Storage | R1 R15 | Despachar una cuadrilla cambia el estado de la alarma (p. ej. a «en atención», R15). |
| 15 | COD Monitoring and Dispatch | `Register Event Normalization` | «include» | `Update Alert Status` | Operational and Historical Storage | R1 R15 | Registrar la normalización cambia el estado de la alarma a «normalizado» (R15). |
| 16 | Administration | `Assign Circuits and Zones to Operator` | «include» | `Persist Operator Assignments` | Operational and Historical Storage | R8 | Asignar circuitos y zonas (R8) exige guardar la asignación. |
| 17 | Administration | `Register Network Location` | «include» | `Persist Network Location` | Operational and Historical Storage | R4 | Registrar la ubicación (R4) exige guardarla. |
| 18 | Administration | `Manage Users, Roles and Permissions` | «include» | `Persist Identity Data` | COD Identity Storage | R3 R10 | Administrar usuarios, roles y permisos (R3) exige guardar identidad. Va al almacenamiento de identidad del COD, separado del operativo. |
| 19 | External Query API | `Query Service Quality Indices` | «include» | `Retrieve Service Quality Indices` | Operational and Historical Storage | R14 | La consulta externa de índices de calidad (R14) lee del almacén operativo sin acceso directo a la base. |
| 20 | External Query API | `Query Consumption Profile History` | «include» | `Retrieve Consumption History` | Operational and Historical Storage | R14 | El historial de consumo (R14) se obtiene del almacén histórico. |
| 21 | Access Control | `Authenticate Credentials` | «include» | `Retrieve Identity Data` | COD Identity Storage | R3 R10 | Autenticar credenciales requiere leer usuario, rol y permisos del almacenamiento de identidad. |
| 22 | Energy Analytics | `Estimate Monthly Balance and Non-Technical Losses` | «include» | `Persist Monthly Balance Results` | Operational and Historical Storage | R7 | El balance y los porcentajes calculados se guardan por transformador, circuito y mes (R7). |
| 23 | Energy Analytics | `Compute Monthly Meter Consumption` | «include» | `Retrieve Historical Measurements` | Operational and Historical Storage | R6 R7 | El consumo mensual de cada medidor se calcula sobre mediciones históricas (R7). |
| 24 | Energy Analytics | `Compute Monthly Macrometer Injection` | «include» | `Retrieve Historical Measurements` | Operational and Historical Storage | R6 R7 | La inyección mensual del macromedidor se calcula sobre mediciones históricas (R7). |
| 25 | Energy Analytics | `Compute Circuit Balance` | «include» | `Retrieve Grid Topology` | Operational and Historical Storage | R7 R9 | Agregar por circuito requiere saber qué transformadores lo componen (R7). |
| 26 | Energy Analytics | `View Energy Balance and Losses` | «include» | `Retrieve Monthly Balance Results` | Operational and Historical Storage | R7 | Mostrar el balance (R7) requiere leer los resultados guardados. |

## 2. Relaciones dentro de cada subsistema

| Subsistema | Caso de uso origen | Relación UML | Caso de uso destino | Condición |
|---|---|---|---|---|
| Telemetry Intake and Event Processing | `Receive AMI Datagram` | «include» | `Extract Datagram Fields` | obligatorio |
| Telemetry Intake and Event Processing | `Receive AMI Datagram` | «include» | `Update Network Operational State` | obligatorio |
| Telemetry Intake and Event Processing | `Classify and Prioritize Event` | «extend» | `Receive AMI Datagram` | event code present |
| Telemetry Intake and Event Processing | `Notify Operators of Event` | «extend» | `Classify and Prioritize Event` | priority requires attention |
| Telemetry Intake and Event Processing | `Notify Operators of Event` | «extend» | `Receive Field Crew Report` | priority requires attention |
| Telemetry Intake and Event Processing | `Update Network Operational State` | «include» | `Calculate Transformer State` | obligatorio |
| Telemetry Intake and Event Processing | `Update Network Operational State` | «include» | `Calculate Circuit State` | obligatorio |
| Telemetry Intake and Event Processing | `Notify Transformer State Change` | «extend» | `Calculate Transformer State` | transformer state changed |
| Telemetry Intake and Event Processing | `Notify Circuit State Change` | «extend» | `Calculate Circuit State` | circuit state changed |
| Field Reporting | `Report Field Event` | «include» | `Select Parameterized Event with Terminal Buttons` | obligatorio |
| Field Reporting | `Report Field Event` | «include» | `Submit Crew Report` | obligatorio |
| COD Monitoring and Dispatch | `Visualize Network State on Map` | «include» | `Show Transformer and Circuit State` | obligatorio |
| COD Monitoring and Dispatch | `Visualize Network State on Map` | «include» | `Show Network Location` | obligatorio |
| COD Monitoring and Dispatch | `Visualize Network State on Map` | «include» | `Restrict View to Assigned Zones` | obligatorio |
| COD Monitoring and Dispatch | `Receive State Change Notification` | «extend» | `Visualize Network State on Map` | state change received |
| COD Monitoring and Dispatch | `View Assigned Circuits and Meters` | «include» | `Restrict View to Assigned Zones` | obligatorio |
| COD Monitoring and Dispatch | `View Assigned Circuits and Meters` | «include» | `Browse Network Hierarchy` | obligatorio |
| Access Control | `Log In` | «include» | `Authenticate Credentials` | obligatorio |
| Energy Analytics | `Refresh Analytics with New Data` | «include» | `Estimate Monthly Balance and Non-Technical Losses` | obligatorio |
| Energy Analytics | `Estimate Monthly Balance and Non-Technical Losses` | «include» | `Compute Transformer Balance` | obligatorio |
| Energy Analytics | `Estimate Monthly Balance and Non-Technical Losses` | «include» | `Compute Circuit Balance` | obligatorio |
| Energy Analytics | `Estimate Monthly Balance and Non-Technical Losses` | «include» | `Compute Non-Technical Loss Percentage` | obligatorio |
| Energy Analytics | `Estimate Monthly Balance and Non-Technical Losses` | «include» | `Identify Critical Transformers and Circuits` | obligatorio |
| Energy Analytics | `Compute Transformer Balance` | «include» | `Compute Monthly Meter Consumption` | obligatorio |
| Energy Analytics | `Compute Transformer Balance` | «include» | `Compute Monthly Macrometer Injection` | obligatorio |
| Energy Analytics | `Compute Circuit Balance` | «include» | `Compute Transformer Balance` | obligatorio |
| Energy Analytics | `Compute Non-Technical Loss Percentage` | «include» | `Compute Transformer Balance` | obligatorio |
| Energy Analytics | `View Critical Elements Ranking` | «extend» | `View Energy Balance and Losses` | ranking requested |

## 3. Asociaciones y generalizaciones de actores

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
| COD Operator Engineer | generalización (especializa a) | `User` |
| Crew Dispatcher | generalización (especializa a) | `User` |
| System Administrator | generalización (especializa a) | `User` |
| Power Quality Engineer | generalización (especializa a) | `User` |

## 4. Cobertura de subsistemas

| Subsistema origen | Subsistema destino | Colaboraciones |
|---|---|---|
| Access Control | COD Identity Storage | 1 |
| Administration | COD Identity Storage | 1 |
| Administration | Operational and Historical Storage | 2 |
| Energy Analytics | Operational and Historical Storage | 5 |
| External Query API | Operational and Historical Storage | 2 |
| COD Monitoring and Dispatch | Operational and Historical Storage | 6 |
| Field Reporting | Telemetry Intake and Event Processing | 1 |
| Telemetry Intake and Event Processing | COD Monitoring and Dispatch | 3 |
| Telemetry Intake and Event Processing | Operational and Historical Storage | 4 |
| Operational and Historical Storage | Telemetry Intake and Event Processing | 1 |

Solo se dibujan colaboraciones con una razón funcional. No se relacionan `Define Event Classification Rules` con `Classify and Prioritize Event`, ni `Register Network Location` con `Show Network Location`: son flujos de datos que pasan por el almacenamiento, no un include ni un extend (ver DP-C4 en `CORRECCIONES_CUC.md`).
