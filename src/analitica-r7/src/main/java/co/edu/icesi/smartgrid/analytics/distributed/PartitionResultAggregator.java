package co.edu.icesi.smartgrid.analytics.distributed;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.domain.DataQualityReport;
import co.edu.icesi.smartgrid.analytics.energy.MonthlyEnergyTable;
import co.edu.icesi.smartgrid.analytics.energy.PartialEnergyMerger;

import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Lógica del {@code ResultAggregator} del Deployment: recibe los resultados de los workers en cualquier
 * orden, descarta los repetidos por {@code taskId} (P04 Idempotent Receiver, necesario con entrega
 * "al menos una vez") y, cuando llegaron todas las tareas esperadas, los une en orden cronológico con
 * {@link PartialEnergyMerger}.
 */
public final class PartitionResultAggregator {

    private final AnalysisConfig cfg;
    private final Map<String, MonthPartitionTask> expected = new LinkedHashMap<>();
    private final Map<String, MonthPartitionWorker.Output> received = new LinkedHashMap<>();
    private long duplicates;

    public PartitionResultAggregator(AnalysisConfig cfg, Collection<MonthPartitionTask> tasks) {
        this.cfg = cfg;
        for (MonthPartitionTask t : tasks) expected.put(t.taskId(), t);
    }

    /** @return false si el resultado es repetido o de una tarea desconocida (se ignora). */
    public synchronized boolean offer(MonthPartitionWorker.Output out) {
        if (!expected.containsKey(out.taskId()) || received.containsKey(out.taskId())) {
            duplicates++;
            return false;
        }
        received.put(out.taskId(), out);
        return true;
    }

    public synchronized boolean isComplete() {
        return received.size() == expected.size();
    }

    public synchronized Set<String> pending() {
        Set<String> p = new java.util.LinkedHashSet<>(expected.keySet());
        p.removeAll(received.keySet());
        return p;
    }

    public synchronized long duplicatesIgnored() {
        return duplicates;
    }

    /** Une todos los parciales. Falla si falta alguna tarea, para no publicar un balance incompleto. */
    public synchronized Merged merge() {
        if (!isComplete()) throw new IllegalStateException("Faltan tareas: " + pending());
        DataQualityReport quality = new DataQualityReport();
        PartialEnergyMerger merger = new PartialEnergyMerger(cfg.semantics(), cfg.decreasePolicy(), cfg.zone(),
                cfg.maxGap(), quality);
        long rows = 0, bytes = 0;
        Map<String, Long> taskMillis = new TreeMap<>();
        var ordered = received.values().stream()
                .sorted(Comparator.comparing(MonthPartitionWorker.Output::month)
                        .thenComparing(o -> expected.get(o.taskId()).file().toString()))
                .toList();
        for (MonthPartitionWorker.Output o : ordered) {
            merger.add(o.partial());
            quality.merge(o.quality());
            rows += o.rowsRead();
            bytes += o.bytesRead();
            taskMillis.put(o.taskId(), o.elapsedNanos() / 1_000_000);
        }
        return new Merged(merger.result(), quality, rows, merger.acceptedReadings(), bytes, ordered.size(), taskMillis);
    }

    public record Merged(MonthlyEnergyTable energy, DataQualityReport quality, long rowsRead, long readingsAccepted,
                         long bytesRead, int tasks, Map<String, Long> taskMillis) {
    }
}
