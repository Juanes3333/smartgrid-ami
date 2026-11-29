package co.edu.icesi.smartgrid.analytics.domain;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * Contadores de anomalías y una muestra acotada de ejemplos para trazabilidad.
 * Mantiene memoria constante aunque se procesen miles de millones de filas.
 */
public final class DataQualityReport {

    private final Map<AnomalyType, Long> counts = new EnumMap<>(AnomalyType.class);
    private final Map<AnomalyType, List<String>> samples = new EnumMap<>(AnomalyType.class);
    private final int maxSamplesPerType;

    public DataQualityReport(int maxSamplesPerType) {
        this.maxSamplesPerType = maxSamplesPerType;
    }

    public DataQualityReport() {
        this(20);
    }

    public void record(AnomalyType type, String detail) {
        counts.merge(type, 1L, Long::sum);
        List<String> list = samples.computeIfAbsent(type, k -> new ArrayList<>());
        if (list.size() < maxSamplesPerType) {
            list.add(detail);
        }
    }

    public long count(AnomalyType type) {
        return counts.getOrDefault(type, 0L);
    }

    public Map<AnomalyType, Long> counts() {
        return Collections.unmodifiableMap(counts);
    }

    public List<String> samples(AnomalyType type) {
        return Collections.unmodifiableList(samples.getOrDefault(type, List.of()));
    }

    /**
     * Reconstruye un tipo de anomalía a partir de su conteo y sus ejemplos (p. ej. al recibir el resultado de
     * un worker serializado). Se suma a lo que ya hubiera, igual que {@link #merge}.
     */
    public void restore(AnomalyType type, long count, List<String> examples) {
        if (count <= 0 && (examples == null || examples.isEmpty())) return;
        counts.merge(type, count, Long::sum);
        List<String> mine = samples.computeIfAbsent(type, k -> new ArrayList<>());
        if (examples != null) {
            for (String s : examples) {
                if (mine.size() >= maxSamplesPerType) break;
                mine.add(s);
            }
        }
    }

    /** Combina otro reporte en este (útil si se procesan particiones por separado). */
    public void merge(DataQualityReport other) {
        other.counts.forEach((t, c) -> counts.merge(t, c, Long::sum));
        other.samples.forEach((t, l) -> {
            List<String> mine = samples.computeIfAbsent(t, k -> new ArrayList<>());
            for (String s : l) {
                if (mine.size() >= maxSamplesPerType) break;
                mine.add(s);
            }
        });
    }
}
