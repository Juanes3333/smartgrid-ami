# simulador-ami

Simuladores de medidores inteligentes y macromedidores que envían datagramas en tiempo real.

**Estado:** primera versión subida por Persona 3 (`src/main/java/co/edu/icesi/smartgrid/simulator/AmiSimulator.java`).

- **Dispositivos:** 720, que son 640 medidores y 80 macromedidores en 80 transformadores. Cada ronda envía una lectura por dispositivo con 16 hilos.
- **Uso:** `AmiSimulator [endpoint|stdout] [rondas] [periodo_s] [alarms]`. `alarms` agrega eventos de prueba en la primera ronda.
- **Formato de los datagramas:** los siete campos con los nombres originales del dataset. Ver [`docs/r7/FORMATO_DATASET_AMI.md`](../../docs/r7/FORMATO_DATASET_AMI.md).
- **Pendiente:** aprobar los códigos de evento de sobrecarga y Last Gasp (`OVERLOAD`, `LAST_GASP`) (3.7).

Compilar: `mvn package`.
