# Correcciones al CUC

Estado: **propuesta de diseño**. No incluye observaciones docentes ni modifica el DOCX.

Archivos: `SmartGrid_CUC_Refinado.drawio/.puml/.svg/.png`, `GUIA_CUC_VISUAL_PARADIGM.md` y `MATRIZ_COLABORACIONES_CUC.md`. Fuente única: `fuentes/cuc2_modelo.py`; se regenera con `python cuc2_gen.py` y `python cuc2_doc.py` desde `salidas/fuentes`. El CUC anterior queda en `salidas/cuc/`.

## 1. Resumen de cambios

| Medida | CUC anterior | CUC refinado |
|---|---|---|
| Casos de uso | 37 | 60 |
| Subsistemas (paquetes) | 7 | 9 (+ 2 sub-áreas del almacenamiento) |
| Actores | 10 (administrador repetido) | 10 (sin repeticiones; `User` abstracto) |
| `include` / `extend` | 22 / 4 | 46 / 8 |
| Colaboraciones entre subsistemas | 1 (`Submit Crew Report` → `Receive Field Crew Report`) | 26 |
| Puntos de extensión explícitos en el caso base | 0 | 8 en 7 casos |
| Conectores | rectas | ortogonales |

## 2. Correcciones obligatorias

| Ref. | Problema del CUC anterior | Corrección aplicada | Justificación |
|---|---|---|---|
| 2.1 | Sin subsistema de almacenamiento: la persistencia estaba fusionada en un solo caso y las consultas dentro de otros subsistemas | Paquete `Operational and Historical Storage` con los 16 casos pedidos, separado en las sub-áreas `Operational Storage` (12) y `Historical Storage` (4: `Retrieve Historical Measurements`, `Persist/Retrieve Monthly Balance Results`, `Retrieve Consumption History`). Se reutilizó `Retrieve Monthly Balance Results` en lugar de duplicarlo en analítica | Es la responsabilidad que el Deployment separa en `OperationalDataNode` y `HistoricalDataNode`. Ver DP-C7 y DP-C8 para los casos cuya ubicación admite alternativa |
| 2.2 | Subsistemas aislados: casi todas las relaciones eran internas | 26 colaboraciones UML entre casos específicos de subsistemas distintos (ver `MATRIZ_COLABORACIONES_CUC.md`) | Cada una responde a una dependencia funcional real: persistir, consultar, notificar. No se añadieron líneas solo para conectar |
| 2.2 | Notificaciones y recepción en COD desconectadas | `Notify Transformer/Circuit State Change` incluyen `Receive State Change Notification`; `Notify Operators of Event` incluye `Receive Event Notification`; `Receive State Change Notification` extiende `Visualize Network State on Map` | La entrega es parte obligatoria de notificar (include); actualizar el mapa al llegar un cambio es condicional (extend). Alternativa: solo flujo de datos (DP-C6) |
| 2.3 | `Update Network Operational State` era un solo caso con una notificación condicional | `Update Network Operational State` incluye `Calculate Transformer State` y `Calculate Circuit State`; `Notify Transformer State Change` y `Notify Circuit State Change` los extienden | Descomposición al nivel del CUC de referencia (estados y notificaciones por separado) |
| 2.4 | Condiciones de extend solo en las etiquetas de las flechas | Puntos de extensión declarados dentro del caso base (compartimento «extension points») y repetidos en la etiqueta del extend: `Receive AMI Datagram`: event code present; `Classify and Prioritize Event`: priority requires attention; `Receive Field Crew Report`: operational event present, priority requires attention; `Calculate Transformer State`: transformer state changed; `Calculate Circuit State`: circuit state changed; `Visualize Network State on Map`: state change received; `View Energy Balance and Losses`: ranking requested | UML 2.5: el extend referencia un punto de extensión del caso base. Las flechas extend apuntan al caso base y las include al incluido (comprobado por script) |
| 2.5 | La criticidad era un extend que dependía de pedir el ranking | `Identify Critical Transformers and Circuits` queda incluido por `Estimate Monthly Balance and Non-Technical Losses` (obligatorio). `View Critical Elements Ranking` extiende `View Energy Balance and Losses` en el punto *ranking requested* (opcional). Se mantiene el cálculo mensual, la consulta de mediciones históricas y la persistencia | La identificación es parte del análisis; solo su visualización es opcional. El umbral sigue sin fijar (DP-C1) |
| 2.6 | `Authenticate User` solo, asociado a cada rol | `User` (actor abstracto) con los cuatro roles que lo especializan; `Log In` y `Log Out` asociados a `User`; `Log In` incluye `Authenticate Credentials`, que incluye `Retrieve Identity Data`. Ningún caso protegido incluye `Log In`: la sesión válida es precondición | Un `include` a `Log In` en todos los casos obligaría a iniciar sesión en cada uno. `Log In`/`Log Out` cubren el ciclo de la sesión (R10, R15) |
| 2.6 | Identidad sin almacenamiento propio | Paquete `COD Identity Storage` con `Persist Identity Data` y `Retrieve Identity Data`, separado del almacenamiento operativo; `Manage Users, Roles and Permissions` y `Authenticate Credentials` colaboran con él | En el Deployment la identidad vive en `OrganizationDB` dentro de `CODNode` |
| 2.7 | `Report Field Event` sin relación con el resto | `Report Field Event` incluye `Select Parameterized Event with Terminal Buttons` y `Submit Crew Report`; `Submit Crew Report` incluye `Receive Field Crew Report`; `Persist Classified Events` extiende `Receive Field Crew Report` en *operational event present*; `Notify Operators of Event` lo extiende en *priority requires attention*. Se conservan `Field Technician` y `Field Terminal` | R1 y R2: el evento de campo ya viene parametrizado, así que no se clasifica; se persiste y se notifica cuando corresponde |
| 2.8 | System Administrator aparecía dos veces | Un solo actor `System Administrator` (un único elemento UML en los tres formatos) | Evita dos elementos distintos para el mismo rol |
| 2.8 | `R15` aparecía como requerimiento de despacho | `R15` se etiqueta en `Update Alert Status`, `Log In` y `Log Out`; `Dispatch Crew to Event` y `Register Event Normalization` llevan `R1` | R15 pide los diagramas de estados de alarmas y sesiones; los casos solo señalan dónde cambia el estado |

## 3. Coherencia con el Deployment definitivo

El CUC solo describe responsabilidades funcionales; no muestra patrones, protocolos, clases ni tecnologías. La tabla relaciona cada subsistema con los nodos y componentes del Deployment (`SmartGrid_Deployment.drawio`), que no se modificó.

| Subsistema del CUC | Nodos del Deployment | Componentes que lo realizan |
|---|---|---|
| Telemetry Intake and Event Processing | IngestionNode, MessageBrokerNode, OperationWorkerNode, NotificationNode | Recepción en `TelemetryGateway`, validación, cola en `AMIExchange`, procesamiento por `TelemetryWorker`/`FieldReportWorker`/`CriticalEventWorker` con `EventProcessor` y `StrategyRegistry`, y notificación con `GridStatePublisher` |
| Field Reporting | FieldTerminalSimNode | Terminal de campo simulada; el reporte entra por `TelemetryGateway` y se procesa en `FieldReportWorker` |
| Operational and Historical Storage | OperationalDataNode, HistoricalDataNode | Esquemas `telemetry`, `alerts · grid_state`, `grid_topology` (operativo) y `historical_readings`, `topology_catalog`, `monthly_balance` (histórico) |
| COD Monitoring and Dispatch | CODNode, NotificationNode, OperatorWorkstation | `CODMonitoringObserver`, `CODModel`, `CODView`, `CODController`, `DashboardClient`; difusión con `NotificationDispatcher` |
| Administration | CODNode | `CODController` y `UserManagement` |
| External Query API | ExternalApiNode, ExternalClientNode | `ExternalQueryProxy` y `ExternalQueryService` |
| Access Control | CODNode | `UserManagement` y sesión del `CODController` |
| COD Identity Storage | CODNode (`OrganizationDB`) | Esquema `organization (users, roles, zones)` |
| Energy Analytics | AnalyticsCoordinatorNode, AnalyticsWorkerNode | `EnergyAnalysisCoordinator`, `EnergyAnalysisWorker [1..*]`, `ResultAggregator`, `EnergyReportService` |

SmartMeterSimNode, MacroMeterSimNode y FieldTerminalSimNode corresponden a los actores dispositivo `Smart Meter`, `Macrometer` y `Field Terminal`. El Deployment nombra `OperationWorkerNode` al nodo que el encargo llama `OperationalWorkerNode`; se usó el nombre del Deployment.

## 4. Cobertura de requerimientos

| Req. | Casos que lo llevan |
|---|---|
| R1 | I4, I8, I5, F3, F1, F2, ST2, ST10, C10, C8, C9, A4 |
| R2 | F2 |
| R3 | A2, ID2, ID1 |
| R4 | I6, I6a, I6b, I7a, I7b, ST3, ST4, ST5, ST7, ST11, C2, C3, C5, C1, A5 |
| R6 | I1, ST3, ST1, ST4, ST2, ST13 |
| R7 | ST6, ST13, ST14, ST15, E5, E4, E3, E1, E6, E7, E8, E11, E9 |
| R8 | ST8, ST9, A3 |
| R9 | ST8, ST6, C4, C7, C6 |
| R10 | L3, L1, L2, ID2, ID1 |
| R11 | E10 |
| R12 | I1, I2 |
| R14 | ST12, ST16, X1, X2 |
| R15 | ST10, L1, L2 |

R4 y R7 quedan cubiertos de punta a punta: R4 desde `Receive AMI Datagram` hasta `Visualize Network State on Map`, con persistencia, consulta y notificación; R7 desde `Refresh Analytics with New Data` hasta `View Energy Balance and Losses`. R5 (notación UML) y R13 (escalabilidad horizontal) no son casos de uso: se tratan en el Deployment.

## 5. Decisiones pendientes y limitaciones

- **DP-C1**: Umbral de criticidad: sin fijar. Lo define el equipo o el profesor.
- **DP-C2**: Las asignaciones de operador (`Retrieve/Persist Operator Assignments`) se ubicaron en el almacenamiento operativo porque el encargo así lo lista. El Deployment guarda las zonas y asignaciones en `OrganizationDB` (CODNode), junto con usuarios y roles. Hay que decidir si se dejan aquí o se mueven al almacenamiento de identidad.
- **DP-C3**: Idioma de los nombres: inglés por la regla del proyecto; el Parcial usa español.
- **DP-C4**: `Define Event Classification Rules` no persiste en ningún almacenamiento del CUC porque el Deployment no lo muestra; falta definir dónde viven las reglas.
- **DP-C5**: El «analista de pérdidas» de R10 se asumió como `Power Quality Engineer`.
- **DP-C6**: Si la entrega de notificaciones al COD se deja como `include` (ahora) o solo como flujo asíncrono sin relación UML.
- **DP-C7**: `Retrieve Grid Topology` es un solo caso que sirve a COD y a analítica; el Deployment tiene dos catálogos (`grid_topology` operativo y `topology_catalog` histórico). Se ubicó en el área operativa.
- **DP-C8**: `Retrieve Service Quality Indices` se ubicó en el área operativa (el Deployment lo lee de `OperationalPersistenceService`); podría pasar al histórico si los índices se calculan sobre historial.

## 6. Validación realizada

- **Geometría** (script `cuc2_gen.py`): 0 líneas sobre casos de uso o actores ajenos; 0 elipses solapadas; 0 elipses fuera de su paquete; 0 relaciones sin ruta; 0 etiquetas sobre casos de uso.
- **Cruces que quedan: 23** entre conectores (de 78), concentrados en el lado derecho, donde cinco actores comparten líneas hacia `User`, COD y los demás paquetes, y en analítica. Se redujeron de 33 a este valor con repasos de reenrutado, pero **no están eliminados**.
- **Solapes parciales:** 4 pares de conectores comparten un tramo cerca de un actor: `ADM>USER` con `ADM>A5`, `ADM>USER` con `OPE>USER`, `DIS>C1` con `DIS>C10`, `USER>L1` con `PQE>USER`.
- **Semántica UML** (comprobada por script): cada `extend` apunta a un caso base que declara el punto de extensión; las asociaciones unen actor y caso; las generalizaciones unen actores; no hay ciclos de `include`.
- **Consistencia entre formatos:** el `.drawio` y el `.puml` salen del mismo modelo; se comprobó que tienen los mismos elementos y relaciones (ver el resumen final).
- **No validado:** el `.puml` no se renderizó (no hay PlantUML) y PlantUML reubicará los elementos; el `.drawio` no se abrió en la aplicación; las flechas y la discontinuidad del `.svg/.png` se dibujan con un renderizador propio. **No se generó `.vpp`**: la habilidad disponible solo genera Deployment y CRC, y el VPP de referencia solo contiene un diagrama de despliegue; no se manipuló ninguna base de VP.
- La especificación de los casos y las condiciones de extend son propuestas del equipo, no observaciones del profesor.
