package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.app.R7AnalysisRunner;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionTask;
import co.edu.icesi.smartgrid.analytics.distributed.PartitionResultAggregator;
import co.edu.icesi.smartgrid.distributed.BrokerTopology;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Una ejecución del análisis distribuido en {@code AnalyticsCoordinatorNode}: el {@code EnergyAnalysisCoordinator}
 * publica las tareas en {@code AnalyticsTaskQueue}, el {@code ResultAggregator} consume {@code AnalyticsResultQueue}
 * hasta tener todas, une los parciales, calcula el balance y escribe los mismos archivos que el monolito
 * (4 CSV, data_quality.txt y run_metadata.properties con el tiempo total de punta a punta).
 */
public final class DistributedAnalysisRun {

    /** Avance: tareas recibidas de las esperadas. */
    public interface Progress {
        void tasksReceived(int completed, int total);
    }

    private DistributedAnalysisRun() {
    }

    /**
     * @param start, t0, cpu0 instante, {@code System.nanoTime()} y CPU del proceso al recibir la solicitud
     * @throws TimeoutException si no llegan todos los resultados en {@code timeoutMin}
     */
    public static EnergyLossAnalysisService.Result execute(Connection conn, Path config, AnalysisConfig cfg,
                                                           EnergyAnalysisCoordinator.Plan plan, boolean purge,
                                                           String workers, long timeoutMin, Progress progress,
                                                           Instant start, long t0, long cpu0) throws Exception {
        ResultAggregator aggregator = new ResultAggregator(plan.analysisId(), cfg, plan.tasks());
        int total = plan.tasks().size();
        System.out.printf("[R7-dist] análisis %s: %d tareas (%s)%n", plan.analysisId(), total, AmqpSupport.brokerLabel());
        CountDownLatch done = new CountDownLatch(1);
        Map<String, Long> arrivalMs = new TreeMap<>();
        long tPublished;
        try (Channel results = conn.createChannel(); Channel tasks = conn.createChannel()) {
            AmqpSupport.declareAnalytics(results);
            if (purge) {
                long pt = results.queuePurge(BrokerTopology.TASK).getMessageCount();
                long pr = results.queuePurge(BrokerTopology.RESULT).getMessageCount();
                System.out.printf("[R7-dist] colas vaciadas: %d tareas y %d resultados viejos%n", pt, pr);
            }
            results.basicQos(4);
            results.basicConsume(BrokerTopology.RESULT, false, (tag, d) -> {
                long dt = d.getEnvelope().getDeliveryTag();
                try {
                    ResultAggregator.Outcome o = aggregator.accept(d.getBody());
                    results.basicAck(dt, false); // el efecto (guardar el parcial) ya está hecho
                    String id = String.valueOf(d.getProperties().getMessageId());
                    long ms = (System.nanoTime() - t0) / 1_000_000;
                    int received = total - aggregator.pending().size();
                    if (o == ResultAggregator.Outcome.ACCEPTED) {
                        synchronized (arrivalMs) {
                            arrivalMs.put(id, ms);
                        }
                        if (progress != null) progress.tasksReceived(received, total);
                    }
                    System.out.printf("[R7-dist] %s %s a los %.1f s; faltan %d%n", o, id, ms / 1000.0, total - received);
                    if (aggregator.isComplete()) done.countDown();
                } catch (Exception e) {
                    System.err.println("[R7-dist] resultado inválido, va a la DLQ: " + e);
                    results.basicNack(dt, false, false);
                }
            }, tag -> { });

            tasks.confirmSelect();
            tasks.addReturnListener(r -> System.err.println("[R7-dist] tarea sin ruta: " + r.getReplyText()));
            for (int i = 0; i < total; i++) {
                MonthPartitionTask t = plan.tasks().get(i);
                AmqpSupport.publishConfirmed(tasks, BrokerTopology.TASK_KEY, plan.analysisId() + "/" + t.taskId(),
                        plan.messages().get(i));
            }
            tPublished = System.nanoTime();
            System.out.printf("[R7-dist] %d tareas publicadas a los %.1f s%n", total, (tPublished - t0) / 1e9);
            if (!done.await(timeoutMin, TimeUnit.MINUTES)) {
                throw new TimeoutException("No llegaron todos los resultados en " + timeoutMin + " min; faltan "
                        + aggregator.pending());
            }
        }
        long tReceived = System.nanoTime();

        PartitionResultAggregator.Merged m = aggregator.merge();
        EnergyLossAnalysisService.Result r = new EnergyLossAnalysisService().analyzeMerged(cfg, m);
        long tProcessed = System.nanoTime();

        Map<String, String> extra = new TreeMap<>();
        extra.put("distributed.analysisId", plan.analysisId());
        extra.put("distributed.broker", AmqpSupport.brokerLabel());
        extra.put("distributed.workers", workers);
        extra.put("distributed.tasks", String.valueOf(m.tasks()));
        extra.put("distributed.duplicatesIgnored", String.valueOf(aggregator.duplicatesIgnored()));
        extra.put("distributed.otherAnalysisIgnored", String.valueOf(aggregator.otherAnalysisIgnored()));
        extra.put("time.tasksPublishedMs", String.valueOf((tPublished - t0) / 1_000_000));
        extra.put("time.allResultsReceivedMs", String.valueOf((tReceived - t0) / 1_000_000));
        m.taskMillis().forEach((id, ms) -> extra.put("task." + id + ".workerMs", String.valueOf(ms)));
        arrivalMs.forEach((id, ms) -> extra.put("arrival." + id + ".ms", String.valueOf(ms)));
        R7AnalysisRunner.writeResults(cfg, config, r, "distributed (RabbitMQ, Coordinator-Worker por mes)",
                "arquitectura-distribuida (energy-analysis-service)", extra, start, t0, tProcessed, cpu0);
        System.out.printf("[R7-dist] resultados recibidos a los %.1f s; total %.1f s%n", (tReceived - t0) / 1e9,
                (System.nanoTime() - t0) / 1e9);
        return r;
    }
}
