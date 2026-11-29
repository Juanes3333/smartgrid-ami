package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.app.R7AnalysisRunner;
import com.rabbitmq.client.Connection;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.YearMonth;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Implementa {@link AnalysisCoordinatorPort} ({@code IAnalisysJob} del Deployment, caso de uso "Request Energy
 * Analysis"): acepta la solicitud de un año, la ejecuta en segundo plano con {@link DistributedAnalysisRun} y
 * guarda el resultado con {@link MonthlyBalanceRepository}. Un análisis a la vez (la cola de resultados es
 * compartida); una segunda solicitud mientras corre otra se rechaza.
 */
public final class AnalysisJobService implements AnalysisCoordinatorPort, AutoCloseable {

    private final Path config;
    private final Connection broker;
    private final MonthlyBalanceRepository repository;
    private final String workers;
    private final long timeoutMin;
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "r7-analysis");
        t.setDaemon(true);
        return t;
    });
    private final Map<String, AnalysisStatus> statuses = new ConcurrentHashMap<>();
    private String running;

    public AnalysisJobService(Path config, Connection broker, MonthlyBalanceRepository repository, String workers,
                              long timeoutMin) {
        this.config = config;
        this.broker = broker;
        this.repository = repository;
        this.workers = workers;
        this.timeoutMin = timeoutMin;
    }

    /** Ya hay un análisis en curso. */
    public static final class BusyException extends IllegalStateException {
        BusyException(String msg) {
            super(msg);
        }
    }

    @Override
    public synchronized AnalysisStatus start(int year) {
        if (running != null) throw new BusyException("Ya hay un análisis en curso: " + running);
        Instant start = Instant.now();
        long t0 = System.nanoTime();
        long cpu0 = R7AnalysisRunner.processCpuNanos();
        AnalysisConfig cfg;
        EnergyAnalysisCoordinator.Plan plan;
        try {
            cfg = AnalysisConfig.load(config);
            plan = new EnergyAnalysisCoordinator(cfg).plan();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        if (plan.tasks().isEmpty() || plan.tasks().stream().map(t -> t.month().getYear()).anyMatch(y -> y != year)) {
            throw new IllegalArgumentException("El año " + year + " no corresponde al histórico configurado ("
                    + plan.tasks().stream().map(t -> t.month()).map(YearMonth::toString).toList() + ")");
        }
        String id = plan.analysisId();
        int total = plan.tasks().size();
        AnalysisStatus queued = new AnalysisStatus(id, AnalysisStatus.State.QUEUED, 0, total, null);
        statuses.put(id, queued);
        running = id;
        executor.submit(() -> {
            statuses.put(id, new AnalysisStatus(id, AnalysisStatus.State.RUNNING, 0, total, null));
            try {
                EnergyLossAnalysisService.Result r = DistributedAnalysisRun.execute(broker, config, cfg, plan, true,
                        workers, timeoutMin,
                        (done, all) -> statuses.put(id, new AnalysisStatus(id, AnalysisStatus.State.RUNNING, done, all, null)),
                        start, t0, cpu0);
                repository.save(id, r);
                statuses.put(id, new AnalysisStatus(id, AnalysisStatus.State.COMPLETED, total, total, null));
                System.out.println("[R7-dist] análisis " + id + " guardado en el repositorio de balances");
            } catch (Throwable e) {
                System.err.println("[R7-dist] análisis " + id + " fallido: " + e);
                AnalysisStatus last = statuses.get(id);
                statuses.put(id, new AnalysisStatus(id, AnalysisStatus.State.FAILED, last.completedTasks(), total,
                        String.valueOf(e.getMessage())));
            } finally {
                synchronized (AnalysisJobService.this) {
                    running = null;
                }
            }
        });
        return queued;
    }

    @Override
    public Optional<AnalysisStatus> status(String analysisId) {
        AnalysisStatus s = statuses.get(analysisId);
        if (s != null) return Optional.of(s);
        try {
            // Análisis guardados antes de reiniciar el servicio.
            return repository.exists(analysisId)
                    ? Optional.of(new AnalysisStatus(analysisId, AnalysisStatus.State.COMPLETED, 0, 0, null))
                    : Optional.empty();
        } catch (Exception e) {
            throw new IllegalStateException("No se pudo consultar el repositorio de balances", e);
        }
    }

    @Override
    public void close() {
        executor.shutdownNow();
    }
}
