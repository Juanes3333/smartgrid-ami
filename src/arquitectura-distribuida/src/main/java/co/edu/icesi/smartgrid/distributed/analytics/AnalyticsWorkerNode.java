package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.distributed.BrokerTopology;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import java.nio.file.Path;
import java.util.concurrent.CountDownLatch;

/**
 * Proceso de un {@code EnergyAnalysisWorker} (nodo {@code AnalyticsWorkerNode}). Se lanzan 1..N copias:
 * compiten por {@code AnalyticsTaskQueue} (P10) con prefetch 1. Por tarea: procesa el mes, publica el
 * resultado en {@code AnalyticsResultQueue} con confirmación del broker y solo entonces hace ACK. Si la tarea
 * falla, NACK sin reencolar: va a {@code DeadLetterQueue} (no hay reencolado infinito).
 *
 * Entrada de {@code energy-analysis-worker.jar}.
 * <pre>AMI_RABBIT_USER=... AMI_RABBIT_PASSWORD=... java -jar energy-analysis-worker.jar config.properties [nombre]</pre>
 * Corre hasta que se detiene el proceso (SIGTERM).
 */
public final class AnalyticsWorkerNode {

    public static void main(String[] args) throws Exception {
        if (args.length < 1 || args.length > 2) {
            System.err.println("Uso: AnalyticsWorkerNode <config.properties> [nombre]");
            System.exit(2);
        }
        String host = System.getenv("HOSTNAME");
        String name = args.length == 2 ? args[1]
                : "worker-" + (host == null || host.isBlank() ? String.valueOf(ProcessHandle.current().pid()) : host);
        EnergyAnalysisWorker worker = new EnergyAnalysisWorker(AnalysisConfig.load(Path.of(args[0])));
        Connection conn = AmqpSupport.connect("r7-" + name);
        Channel in = conn.createChannel();
        Channel out = conn.createChannel();
        AmqpSupport.declareAnalytics(in);
        out.confirmSelect();
        out.addReturnListener(r -> System.err.printf("[%s] resultado sin ruta: %s %s%n", name, r.getReplyText(),
                r.getRoutingKey()));
        in.basicQos(1);
        in.basicConsume(BrokerTopology.TASK, false, (tag, d) -> {
            long tag0 = d.getEnvelope().getDeliveryTag();
            try {
                EnergyAnalysisWorker.Handled h = worker.handle(d.getBody());
                AmqpSupport.publishConfirmed(out, BrokerTopology.RESULT_KEY, h.analysisId() + "/" + h.taskId(),
                        h.resultJson());
                in.basicAck(tag0, false);
                System.out.printf("[%s] tarea %s: %,d filas en %.1f s (%d bytes de resultado)%n", name, h.taskId(),
                        h.rowsRead(), h.elapsedMs() / 1000.0, h.resultJson().length);
            } catch (Exception e) {
                System.err.printf("[%s] tarea fallida, va a la DLQ: %s%n", name, e);
                in.basicNack(tag0, false, false);
            }
        }, tag -> System.err.printf("[%s] consumo cancelado%n", name));
        System.out.printf("[%s] esperando tareas en %s (%s)%n", name, BrokerTopology.TASK, AmqpSupport.brokerLabel());
        CountDownLatch stop = new CountDownLatch(1);
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            long cpu = co.edu.icesi.smartgrid.analytics.app.R7AnalysisRunner.processCpuNanos();
            long heap = 0;
            for (var p : java.lang.management.ManagementFactory.getMemoryPoolMXBeans()) {
                if (p.getType() == java.lang.management.MemoryType.HEAP && p.getPeakUsage() != null) heap += p.getPeakUsage().getUsed();
            }
            System.out.printf("[%s] fin: CPU del proceso %d ms, heap pico %.1f MB%n", name, cpu / 1_000_000, heap / 1048576.0);
            try { conn.close(5_000); } catch (Exception ignored) { }
            stop.countDown();
        }));
        stop.await();
    }
}
