package co.edu.icesi.smartgrid.analytics.energy;

import java.time.YearMonth;
import java.util.Collections;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeSet;

/** Resultado de {@link MonthlyEnergyAggregator}: kWh por dispositivo y mes. */
public final class MonthlyEnergyTable {

    private final Map<String, ? extends Map<YearMonth, Double>> energy;
    private final Map<String, Long> readingCounts;

    public MonthlyEnergyTable(Map<String, ? extends Map<YearMonth, Double>> energy, Map<String, Long> readingCounts) {
        this.energy = Collections.unmodifiableMap(energy);
        this.readingCounts = Collections.unmodifiableMap(readingCounts);
    }

    /** Energía del dispositivo en el mes; vacío si el dispositivo no tiene datos que cubran ese mes. */
    public OptionalDouble get(String deviceId, YearMonth month) {
        Map<YearMonth, Double> m = energy.get(deviceId);
        if (m == null) return OptionalDouble.empty();
        Double v = m.get(month);
        return v == null ? OptionalDouble.empty() : OptionalDouble.of(v);
    }

    public boolean hasDevice(String deviceId) {
        return energy.containsKey(deviceId);
    }

    public Set<String> devices() {
        return energy.keySet();
    }

    public long readingCount(String deviceId) {
        return readingCounts.getOrDefault(deviceId, 0L);
    }

    /** Todos los meses que aparecen en algún dispositivo, ordenados. */
    public Set<YearMonth> months() {
        Set<YearMonth> s = new TreeSet<>();
        energy.values().forEach(m -> s.addAll(m.keySet()));
        return s;
    }
}
