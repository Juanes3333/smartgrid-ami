package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.app.R7AnalysisRunner;
import com.rabbitmq.client.Connection;
import com.sun.net.httpserver.HttpServer;

import java.nio.file.Path;
import java.time.Instant;
import java.util.concurrent.CountDownLatch;

/**
 * Entrada de {@code energy-analysis-service.jar}, el nodo {@code AnalyticsCoordinatorNode} del Deployment:
 * {@code EnergyAnalysisCoordinator}, {@code ResultAggregator}, {@code MonthlyBalanceRepository} y
 * {@code EnergyReportService}.
 * <pre>
 * serve &lt;config.properties&gt;   servicio HTTP (IAnalisysJob + IBalanceQuery); puerto AMI_HTTP_PORT (8080),
 *                              interfaz AMI_HTTP_BIND (127.0.0.1)
 * run &lt;config.properties&gt; [--purge] [--timeout-min=60] [--workers=N]   un análisis y termina
 * </pre>
 * Broker: {@code AMI_RABBIT_*}. Repositorio: PostgreSQL si hay {@code AMI_HISTDB_URL} (con {@code AMI_HISTDB_USER}
 * y {@code AMI_HISTDB_PASSWORD}); si no, en memoria (solo pruebas). Credenciales solo por entorno.
 */
public final class AnalyticsCoordinatorNode {

    public static void main(String[] args) throws Exception {
        if (args.length < 2 || !(args[0].equals("serve") || args[0].equals("run"))) {
            System.err.println("Uso: serve <config.properties> | run <config.properties> [--purge] [--timeout-min=60] [--workers=N]");
            System.exit(2);
        }
        Path config = Path.of(args[1]);
        boolean purge = false;
        long timeoutMin = 60;
        String workers = env("AMI_R7_WORKERS", "n/d");
        for (int i = 2; i < args.length; i++) {
            if (args[i].equals("--purge")) purge = true;
            else if (args[i].startsWith("--timeout-min=")) timeoutMin = Long.parseLong(args[i].substring(14));
            else if (args[i].startsWith("--workers=")) workers = args[i].substring(10);
            else throw new IllegalArgumentException("Argumento desconocido: " + args[i]);
        }
        try (MonthlyBalanceRepository repo = repositoryFromEnv();
             Connection conn = AmqpSupport.connect("r7-energy-analysis-service")) {
            if (args[0].equals("run")) {
                Instant start = Instant.now();
                long t0 = System.nanoTime();
                long cpu0 = R7AnalysisRunner.processCpuNanos();
                AnalysisConfig cfg = AnalysisConfig.load(config);
                EnergyAnalysisCoordinator.Plan plan = new EnergyAnalysisCoordinator(cfg).plan();
                EnergyLossAnalysisService.Result r = DistributedAnalysisRun.execute(conn, config, cfg, plan, purge,
                        workers, timeoutMin, null, start, t0, cpu0);
                repo.save(plan.analysisId(), r);
                return;
            }
            AnalysisConfig.load(config); // falla temprano si la configuración es inválida
            try (AnalysisJobService jobs = new AnalysisJobService(config, conn, repo, workers, timeoutMin)) {
                int port = Integer.parseInt(env("AMI_HTTP_PORT", "8080"));
                HttpServer server = AnalyticsHttpApi.start(env("AMI_HTTP_BIND", "127.0.0.1"), port, jobs,
                        new EnergyReportService(repo));
                System.out.printf("[R7-api] energy-analysis-service en %s:%d (broker %s, repositorio %s)%n",
                        env("AMI_HTTP_BIND", "127.0.0.1"), port, AmqpSupport.brokerLabel(),
                        repo instanceof JdbcMonthlyBalanceRepository ? "PostgreSQL" : "memoria");
                CountDownLatch stop = new CountDownLatch(1);
                Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                    server.stop(1);
                    stop.countDown();
                }));
                stop.await();
            }
        }
    }

    static MonthlyBalanceRepository repositoryFromEnv() throws Exception {
        String url = System.getenv("AMI_HISTDB_URL");
        if (url == null || url.isBlank()) {
            System.err.println("[R7] AMI_HISTDB_URL no configurada: repositorio de balances EN MEMORIA (solo pruebas)");
            return new InMemoryMonthlyBalanceRepository();
        }
        String pass = System.getenv("AMI_HISTDB_PASSWORD");
        if (pass == null || pass.isBlank()) throw new IllegalStateException("Configura AMI_HISTDB_PASSWORD");
        return new JdbcMonthlyBalanceRepository(url, env("AMI_HISTDB_USER", "ami_r7"), pass);
    }

    private static String env(String name, String def) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? def : v;
    }
}
