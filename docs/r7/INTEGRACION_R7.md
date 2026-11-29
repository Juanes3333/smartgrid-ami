# Cómo invocar el análisis R7 (balance energético y pérdidas no técnicas)

El análisis es una **librería Java 17 sin dependencias** (`src/analitica-r7/`), más una CLI.
- **Monolito:** invocación directa y síncrona (acordado con Persona 3).
- **Distribuido:** RabbitMQ con mensajes JSON (acordado con Persona 3). El esquema de los mensajes sigue pendiente; ver `docs/coordinacion/RESPUESTA_PERSONA2_DISTRIBUIDO.md`. No se usa ZeroC Ice.

## 1. Agregarla a tu proyecto

**Opción A, jar directo:** `src/analitica-r7/target/analitica-r7-0.1.0-SNAPSHOT.jar` (después de `mvn package`) en el classpath.

**Opción B, Maven:**
```bash
cd src/analitica-r7 && mvn install      # 38 pruebas, todas pasan
```
```xml
<dependency>
  <groupId>co.edu.icesi.smartgrid</groupId>
  <artifactId>analitica-r7</artifactId>
  <version>0.1.0-SNAPSHOT</version>
</dependency>
```
(groupId y versión son provisionales.)

## 2. Monolito: invocación directa (síncrona, un hilo)

### 2a. Análisis del año desde el CSV histórico (lo que pide el PDF para el monolito)
```java
import co.edu.icesi.smartgrid.analytics.app.*;
import co.edu.icesi.smartgrid.analytics.balance.*;

AnalysisConfig cfg = AnalysisConfig.load(Path.of("r7-205m05.properties"));
EnergyLossAnalysisService.Result r = new EnergyLossAnalysisService()
        .run(cfg, filas -> System.out.println("procesadas " + filas));

for (CriticalityClassifier.Summary s : r.transformerSummary()) {   // ordenado por % anual desc.
    System.out.printf("%s %s %.2f%%%n", s.entityId(), s.circuitId(), s.annualLossPct());
}
List<MonthlyBalance> mensual = r.transformerMonthly();              // 80 × 12 filas
List<MonthlyBalance> circuitos = r.circuitMonthly();                // 4 × 12 filas
```

### 2b. Si las lecturas vienen de tu base de datos (no del CSV)
El núcleo no depende del CSV. Le pasas lecturas en orden cronológico por dispositivo:
```java
DataQualityReport q = new DataQualityReport();
MonthlyEnergyAggregator agg = new MonthlyEnergyAggregator(
        EnergySemantics.CUMULATIVE, CounterDecreasePolicy.SKIP_INTERVAL, ZoneOffset.UTC, null, q);

// por cada fila de tu BD, ordenada por (meter_id, timestamp):
agg.accept(new MeterReading(meterId, timestamp /* Instant */, energiaAcumuladaKwh));

GridTopology topo = new GridTopology();
topo.addSmartMeter("SM-0001", "T-101");        // desde medidores.csv
topo.addMacroMeter("MACRO-T-101", "T-101");    // desde transformadores.csv
topo.addTransformerToCircuit("T-101", "MT-01");

EnergyLossAnalysisService.Result r = new EnergyLossAnalysisService().analyze(
        topo, agg.result(), List.of(), /*umbral%*/ null, 1, q, 0, 0, agg.acceptedReadings(), 0, 0);
```
`timestamp`: el dataset trae `2025-01-01 00:00:30` sin zona. Interprétalo como UTC
(`LocalDateTime.parse(...).toInstant(ZoneOffset.UTC)`) para que coincida con mis resultados.

## 3. CLI (para las pruebas experimentales)
```bash
java -Xmx4g -jar analitica-r7.jar r7-205m05.properties
```
Genera `transformer_monthly.csv`, `circuit_monthly.csv`, `*_summary.csv`, `data_quality.txt` y
`run_metadata.properties`. Este último incluye tiempo, CPU, heap, filas y bytes, y sirve directamente
para la comparación monolito vs. distribuido.

## 4. Línea base medida (monolito, secuencial)

En 205m05 (8 núcleos, 31 GiB, Java 17.0.21), 2026-11-25. Carpeta `resultados/r7/anual_2025/`:

| Métrica | Valor |
|---|---|
| Filas | 756 864 000 (47,3 GB) |
| Tiempo total | **461,8 s (7 min 42 s)** |
| CPU | 448,6 s (97 % de 1 núcleo) |
| Memoria | heap pico 328 MB, RSS 397 MB |
| Validación | coincide con `balance_mensual_referencia.csv` en 960/960 filas (≤ 0,01 pp) |

El archivo de telemetría está ordenado **por mes → por dispositivo → por tiempo**. Eso permite partir
el trabajo por mes o por dispositivo en la versión distribuida, si así lo decide el Deployment de Persona 1.
