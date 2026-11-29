package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionPlanner;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionTask;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * {@code EnergyAnalysisCoordinator} del Deployment: crea un {@code analysisId} (UUID) y divide el histórico
 * en una tarea por mes y archivo (DP-06) con {@link MonthPartitionPlanner} del núcleo R7.
 * Sin transporte: {@link AnalyticsCoordinatorNode} publica las tareas en RabbitMQ.
 */
public final class EnergyAnalysisCoordinator {

    private final AnalysisConfig cfg;

    public EnergyAnalysisCoordinator(AnalysisConfig cfg) {
        this.cfg = cfg;
    }

    public record Plan(String analysisId, List<MonthPartitionTask> tasks, List<byte[]> messages) {
    }

    public Plan plan() throws IOException {
        String analysisId = UUID.randomUUID().toString();
        List<MonthPartitionTask> tasks = new MonthPartitionPlanner().plan(cfg);
        List<byte[]> messages = new ArrayList<>();
        for (MonthPartitionTask t : tasks) messages.add(AnalysisMessages.encodeTask(analysisId, t));
        return new Plan(analysisId, List.copyOf(tasks), List.copyOf(messages));
    }
}
