package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionTask;
import co.edu.icesi.smartgrid.analytics.distributed.PartitionResultAggregator;

import java.io.IOException;
import java.util.Collection;
import java.util.Set;

/**
 * {@code ResultAggregator} del Deployment: recibe los resultados JSON de un análisis y los une con
 * {@link PartitionResultAggregator} del núcleo R7. Idempotente (P04): un {@code (analysisId, taskId)}
 * repetido se ignora. Los resultados de otro {@code analysisId} también se ignoran: el prototipo atiende un
 * análisis a la vez por cola de resultados. Sin transporte: {@link AnalyticsCoordinatorNode} lo conecta.
 *
 * <p>Los parciales se guardan en memoria: si este proceso se cae, el análisis se relanza completo.
 */
public final class ResultAggregator {

    public enum Outcome { ACCEPTED, DUPLICATE, OTHER_ANALYSIS }

    private final String analysisId;
    private final PartitionResultAggregator delegate;
    private long otherAnalysis;

    public ResultAggregator(String analysisId, AnalysisConfig cfg, Collection<MonthPartitionTask> tasks) {
        this.analysisId = analysisId;
        this.delegate = new PartitionResultAggregator(cfg, tasks);
    }

    public synchronized Outcome accept(byte[] resultJson) throws IOException {
        AnalysisMessages.TaskResult r = AnalysisMessages.decodeResult(resultJson);
        if (!analysisId.equals(r.analysisId())) {
            otherAnalysis++;
            return Outcome.OTHER_ANALYSIS;
        }
        return delegate.offer(r.output()) ? Outcome.ACCEPTED : Outcome.DUPLICATE;
    }

    public synchronized boolean isComplete() {
        return delegate.isComplete();
    }

    public synchronized Set<String> pending() {
        return delegate.pending();
    }

    public synchronized long duplicatesIgnored() {
        return delegate.duplicatesIgnored();
    }

    public synchronized long otherAnalysisIgnored() {
        return otherAnalysis;
    }

    /** Une los parciales; falla si falta alguna tarea. */
    public synchronized PartitionResultAggregator.Merged merge() {
        return delegate.merge();
    }
}
