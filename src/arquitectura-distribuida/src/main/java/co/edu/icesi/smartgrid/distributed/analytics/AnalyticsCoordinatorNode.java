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

/**
 * Proceso del nodo {@code AnalyticsCoordinatorNode}: {@code EnergyAnalysisCoordinator} + {@code ResultAggregator}.
 * Publica las tareas de un análisis, espera los resultados de los workers, los une y escribe los mismos archivos
 * que el monolito (4 CSV, data_quality.txt y run_metadata.properties con el tiempo total de punta a punta).
 *
 * <pre>AMI_RABBIT_USER=... AMI_RABBIT_PASSWORD=... java -cp ... AnalyticsCoordinatorNode config.properties
 *      [--purge] [--timeout-min=60] [--workers=N]</pre>
 * {@code --purge} vacía las colas de tareas y resultados antes de empezar (restos de corridas anteriores).
 * {@code --workers} solo se anota en los metadatos: los workers se lanzan aparte.
 */
public final class AnalyticsCoordinatorNode {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            System.err.println("Uso: AnalyticsCoordinatorNode <config.properties> [--purge] [--timeout-min=60] [--workers=N]");
            System.exit(2);
        }
        Path config = Path.of(args[0]);
        boolean purge = false;
        long timeoutMin = 60;
        String workers = "n/d";
        for (int i = 1; i < args.length; i++) {
            if (args[i].equals("--purge")) purge = true;
            else if (args[i].startsWith("--timeout-min=")) timeoutMin = Long.parseLong(args[i].substring(14));
            else if (args[i].startsWith("--workers=")) workers = args[i].substring(10);
            else throw new IllegalArgumentException("Argumento desconocido: " + args[i]);
        }

        AnalysisConfig cfg = AnalysisConfig.load(config);
        Instant start = Instant.now();
        long t0 = System.nanoTime();
        long cpu0 = R7AnalysisRunner.processCpuNanos();

        EnergyAnalysisCoordinator.Plan plan = new EnergyAnalysisCoordinator(cfg).plan();
        ResultAggregator aggregator = new ResultAggregator(plan.analysisId(), cfg, plan.tasks());
        System.out.printf("[R7-dist] análisis %s: %d tareas (%s)%n", plan.analysisId(), plan.tasks().size(),
                AmqpSupport.brokerLabel());

        CountDownLatch done = new CountDownLatch(1);
        Map<String, Long> arrivalMs = new TreeMap<>();
        long tPublished;
        try (Connection conn = AmqpSupport.connect("r7-coordinator")) {
            Channel results = conn.createChannel();
            Channel tasks = conn.createChannel();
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
                    String id = d.getProperties().getMessageId();
                    long ms = (System.nanoTime() - t0) / 1_000_000;
                    if (o == ResultAggregator.Outcome.ACCEPTED) {
                        synchronized (arrivalMs) { arrivalMs.put(String.valueOf(id), ms); }
                    }
                    System.out.printf("[R7-dist] %s %s a los %.1f s; faltan %d%n", o, id, ms / 1000.0,
                            aggregator.pending().size());
                    if (aggregator.isComplete()) done.countDown();
                } catch (Exception e) {
                    System.err.println("[R7-dist] resultado inválido, va a la DLQ: " + e);
                    results.basicNack(dt, false, false);
                }
            }, tag -> { });

            tasks.confirmSelect();
            tasks.addReturnListener(r -> System.err.println("[R7-dist] tarea sin ruta: " + r.getReplyText()));
            for (int i = 0; i < plan.tasks().size(); i++) {
                MonthPartitionTask t = plan.tasks().get(i);
                AmqpSupport.publishConfirmed(tasks, BrokerTopology.TASK_KEY, plan.analysisId() + "/" + t.taskId(),
                        plan.messages().get(i));
            }
            tPublished = System.nanoTime();
            System.out.printf("[R7-dist] %d tareas publicadas en %.1f s%n", plan.tasks().size(), (tPublished - t0) / 1e9);

            if (!done.await(timeoutMin, TimeUnit.MINUTES)) {
                System.err.println("[R7-dist] tiempo agotado; faltan: " + aggregator.pending());
                System.exit(1);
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
                "arquitectura-distribuida (AnalyticsCoordinatorNode)", extra, start, t0, tProcessed, cpu0);
        System.out.printf("[R7-dist] resultados recibidos a los %.1f s; total %.1f s%n", (tReceived - t0) / 1e9,
                (System.nanoTime() - t0) / 1e9);
    }
}
