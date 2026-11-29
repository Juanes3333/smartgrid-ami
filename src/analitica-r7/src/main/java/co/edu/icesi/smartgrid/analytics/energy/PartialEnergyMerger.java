package co.edu.icesi.smartgrid.analytics.energy;

import co.edu.icesi.smartgrid.analytics.domain.CounterDecreasePolicy;
import co.edu.icesi.smartgrid.analytics.domain.DataQualityReport;
import co.edu.icesi.smartgrid.analytics.domain.EnergySemantics;
import co.edu.icesi.smartgrid.analytics.domain.MeterReading;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;

/**
 * Une resultados parciales ({@link PartialEnergy}) en la misma {@link MonthlyEnergyTable} que produciría
 * el procesamiento secuencial de todas las lecturas. Es la lógica del {@code ResultAggregator} del
 * Deployment (P09 Coordinator-Worker), independiente del transporte (colas, archivos o llamadas).
 *
 * <p>Las particiones se agregan <b>en orden cronológico</b> y no deben solaparse en el tiempo (por ejemplo,
 * una por mes). Para cada dispositivo, el intervalo entre la última lectura de la partición anterior y la
 * primera de la nueva se calcula con las mismas reglas de {@link MonthlyEnergyAggregator} (diferencia,
 * reparto entre meses, huecos, disminuciones del contador), así que el resultado coincide con el secuencial.
 * Si dos particiones se solapan, la anomalía queda registrada y ese intervalo de frontera no se suma.
 */
public final class PartialEnergyMerger {

    private final EnergySemantics semantics;
    private final CounterDecreasePolicy decreasePolicy;
    private final ZoneId zone;
    private final Duration maxGap;
    private final DataQualityReport quality;
    private final Map<String, State> devices = new HashMap<>();
    private long acceptedReadings;
    private int partitions;

    public PartialEnergyMerger(EnergySemantics semantics, CounterDecreasePolicy decreasePolicy, ZoneId zone,
                               Duration maxGap, DataQualityReport quality) {
        this.semantics = Objects.requireNonNull(semantics);
        this.decreasePolicy = Objects.requireNonNull(decreasePolicy);
        this.zone = Objects.requireNonNull(zone);
        this.maxGap = maxGap;
        this.quality = Objects.requireNonNull(quality);
    }

    /** Agrega la siguiente partición en orden cronológico. */
    public void add(PartialEnergy partial) {
        partitions++;
        acceptedReadings += partial.acceptedReadings();
        partial.devices().forEach((id, seg) -> {
            State known = devices.get(id);
            final State st = known != null ? known : new State();
            if (known == null) {
                devices.put(id, st);
            } else if (semantics == EnergySemantics.CUMULATIVE) {
                stitch(id, st, seg);
            }
            seg.monthly().forEach((ym, kwh) -> st.monthly.merge(ym, kwh, Double::sum));
            st.readings += seg.readings();
            if (st.lastTs == null || seg.lastTs().isAfter(st.lastTs)) {
                st.lastTs = seg.lastTs();
                st.lastValue = seg.lastValue();
            }
        });
    }

    /** Intervalo de frontera: última lectura conocida → primera lectura de la nueva partición. */
    private void stitch(String id, State st, PartialEnergy.DeviceSegment seg) {
        MonthlyEnergyAggregator boundary = new MonthlyEnergyAggregator(semantics, decreasePolicy, zone, maxGap, quality);
        boundary.accept(new MeterReading(id, st.lastTs, st.lastValue));
        boundary.accept(new MeterReading(id, seg.firstTs(), seg.firstValue()));
        if (boundary.acceptedReadings() < 2) {
            // Solapamiento: la anomalía (duplicado o desorden) ya quedó registrada en quality.
            if (seg.firstTs().equals(st.lastTs) && seg.firstValue() == st.lastValue) {
                // Duplicado exacto: el secuencial lo habría descartado sin efecto sobre la energía.
                st.readings--;
                acceptedReadings--;
            }
            return;
        }
        boundary.partial().devices().get(id).monthly()
                .forEach((ym, kwh) -> st.monthly.merge(ym, kwh, Double::sum));
    }

    public int partitions() {
        return partitions;
    }

    public long acceptedReadings() {
        return acceptedReadings;
    }

    public DataQualityReport quality() {
        return quality;
    }

    public MonthlyEnergyTable result() {
        Map<String, TreeMap<YearMonth, Double>> out = new HashMap<>();
        Map<String, Long> counts = new HashMap<>();
        devices.forEach((id, st) -> {
            out.put(id, new TreeMap<>(st.monthly));
            counts.put(id, st.readings);
        });
        return new MonthlyEnergyTable(out, counts);
    }

    private static final class State {
        Instant lastTs;
        double lastValue;
        long readings;
        final Map<YearMonth, Double> monthly = new HashMap<>();
    }
}
