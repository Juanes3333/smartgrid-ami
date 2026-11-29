package co.edu.icesi.smartgrid.analytics.energy;

import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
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
 * Convierte un flujo de lecturas en energía mensual (kWh) por dispositivo, procesando en streaming:
 * solo guarda, por dispositivo, la última lectura válida y los totales mensuales.
 *
 * <p>Reglas (ver docs/r7/ANALYTICS_DESIGN.md):
 * <ul>
 *   <li>CUMULATIVE: energía del intervalo = valor actual - valor anterior. Si el intervalo cruza uno o
 *       más límites de mes, la energía se reparte proporcionalmente al tiempo transcurrido en cada mes
 *       (interpolación lineal del contador). La primera lectura de cada dispositivo solo fija la base.</li>
 *   <li>INTERVAL: el valor se suma al mes de su marca de tiempo.</li>
 *   <li>Requiere que las lecturas de un mismo dispositivo lleguen en orden cronológico; las que llegan
 *       desordenadas se descartan y se cuentan como {@link AnomalyType#OUT_OF_ORDER}.</li>
 * </ul>
 */
public final class MonthlyEnergyAggregator {

    private final EnergySemantics semantics;
    private final CounterDecreasePolicy decreasePolicy;
    private final ZoneId zone;
    private final Duration maxGap; // puede ser null: sin control de huecos
    private final DataQualityReport quality;
    private final Map<String, DeviceState> devices = new HashMap<>();
    private long acceptedReadings;

    public MonthlyEnergyAggregator(EnergySemantics semantics,
                                   CounterDecreasePolicy decreasePolicy,
                                   ZoneId zone,
                                   Duration maxGap,
                                   DataQualityReport quality) {
        this.semantics = Objects.requireNonNull(semantics);
        this.decreasePolicy = Objects.requireNonNull(decreasePolicy);
        this.zone = Objects.requireNonNull(zone);
        this.maxGap = maxGap;
        this.quality = Objects.requireNonNull(quality);
    }

    public void accept(MeterReading r) {
        if (r.deviceId() == null || r.deviceId().isBlank() || r.timestamp() == null) {
            quality.record(AnomalyType.UNPARSEABLE_ROW, String.valueOf(r));
            return;
        }
        double v = r.kwh();
        if (Double.isNaN(v) || Double.isInfinite(v) || v < 0) {
            quality.record(AnomalyType.INVALID_ENERGY_VALUE, r.toString());
            return;
        }
        DeviceState s = devices.computeIfAbsent(r.deviceId(), k -> new DeviceState());

        if (s.lastTs != null) {
            int cmp = r.timestamp().compareTo(s.lastTs);
            if (cmp < 0) {
                quality.record(AnomalyType.OUT_OF_ORDER, r + " last=" + s.lastTs);
                return;
            }
            if (cmp == 0) {
                if (v == s.lastValue) {
                    quality.record(AnomalyType.DUPLICATE_READING, r.toString());
                } else {
                    quality.record(AnomalyType.CONFLICTING_DUPLICATE, r + " previous=" + s.lastValue);
                }
                return;
            }
        }

        if (semantics == EnergySemantics.INTERVAL) {
            s.add(YearMonth.from(r.timestamp().atZone(zone)), v);
        } else if (s.lastTs != null) {
            if (maxGap != null && Duration.between(s.lastTs, r.timestamp()).compareTo(maxGap) > 0) {
                quality.record(AnomalyType.LONG_GAP, r.deviceId() + " " + s.lastTs + " -> " + r.timestamp());
            }
            double delta = v - s.lastValue;
            if (delta < 0) {
                quality.record(AnomalyType.COUNTER_DECREASE, r + " previous=" + s.lastValue);
                if (decreasePolicy == CounterDecreasePolicy.ASSUME_RESET_FROM_ZERO) {
                    distribute(s, s.lastTs, r.timestamp(), v);
                }
                // SKIP_INTERVAL: no se suma nada; la nueva lectura queda como base.
            } else {
                distribute(s, s.lastTs, r.timestamp(), delta);
            }
        }
        if (s.firstTs == null) {
            s.firstTs = r.timestamp();
            s.firstValue = v;
        }
        s.lastTs = r.timestamp();
        s.lastValue = v;
        s.readings++;
        acceptedReadings++;
    }

    /** Reparte {@code energy} del intervalo (from, to] entre los meses que cubre, proporcional al tiempo. */
    private void distribute(DeviceState s, Instant from, Instant to, double energy) {
        long totalNanos = Duration.between(from, to).toNanos();
        Instant cursor = from;
        while (cursor.isBefore(to)) {
            YearMonth ym = YearMonth.from(cursor.atZone(zone));
            Instant monthEnd = ym.plusMonths(1).atDay(1).atStartOfDay(zone).toInstant();
            Instant segEnd = monthEnd.isBefore(to) ? monthEnd : to;
            if (segEnd.equals(to) && cursor.equals(from)) {
                s.add(ym, energy); // caso común: todo el intervalo en un mes, sin redondeo
                return;
            }
            double fraction = (double) Duration.between(cursor, segEnd).toNanos() / totalNanos;
            s.add(ym, energy * fraction);
            cursor = segEnd;
        }
    }

    public long acceptedReadings() {
        return acceptedReadings;
    }

    public int deviceCount() {
        return devices.size();
    }

    public DataQualityReport quality() {
        return quality;
    }

    /** Energía mensual por dispositivo (kWh). Copia ordenada por mes. */
    public MonthlyEnergyTable result() {
        Map<String, TreeMap<YearMonth, Double>> out = new HashMap<>();
        Map<String, Long> counts = new HashMap<>();
        devices.forEach((id, st) -> {
            out.put(id, new TreeMap<>(st.monthly));
            counts.put(id, st.readings);
        });
        return new MonthlyEnergyTable(out, counts);
    }

    /**
     * Estado parcial de esta partición: por dispositivo, primera y última lectura aceptada y energía
     * mensual de los intervalos internos. Lo une {@link PartialEnergyMerger} con las demás particiones.
     */
    public PartialEnergy partial() {
        Map<String, PartialEnergy.DeviceSegment> out = new HashMap<>();
        devices.forEach((id, st) -> {
            if (st.firstTs != null) {
                out.put(id, new PartialEnergy.DeviceSegment(st.firstTs, st.firstValue, st.lastTs, st.lastValue,
                        st.readings, new TreeMap<>(st.monthly)));
            }
        });
        return new PartialEnergy(out, acceptedReadings);
    }

    private static final class DeviceState {
        Instant firstTs;
        double firstValue;
        Instant lastTs;
        double lastValue;
        long readings;
        final Map<YearMonth, Double> monthly = new HashMap<>();

        void add(YearMonth ym, double kwh) {
            monthly.merge(ym, kwh, Double::sum);
        }
    }
}
