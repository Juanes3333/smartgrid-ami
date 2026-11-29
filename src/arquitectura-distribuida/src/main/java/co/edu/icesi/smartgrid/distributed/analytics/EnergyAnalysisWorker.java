package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionWorker;
import co.edu.icesi.smartgrid.analytics.io.ReadingFiles;

import java.io.IOException;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Set;

/**
 * {@code EnergyAnalysisWorker} del Deployment (P09 Coordinator-Worker, P10 Competing Consumers): recibe una
 * tarea JSON, procesa su mes con {@link MonthPartitionWorker} del núcleo R7 y devuelve el resultado JSON.
 * Sin transporte: {@link AnalyticsWorkerNode} lo conecta a RabbitMQ.
 *
 * <p>Solo procesa archivos de lecturas que estén en la configuración local del worker, para que un mensaje
 * no pueda hacerle leer otro archivo del servidor.
 */
public final class EnergyAnalysisWorker {

    private final MonthPartitionWorker worker;
    private final Set<Path> allowedFiles = new HashSet<>();

    public EnergyAnalysisWorker(AnalysisConfig cfg) throws IOException {
        this.worker = new MonthPartitionWorker(cfg);
        for (Path f : ReadingFiles.resolve(cfg.readingPaths(), cfg.readingGlob())) allowedFiles.add(normalize(f));
    }

    /** Resultado de una tarea, ya serializado, con datos para el log. */
    public record Handled(String analysisId, String taskId, byte[] resultJson, long rowsRead, long elapsedMs) {
    }

    public Handled handle(byte[] taskJson) throws IOException {
        AnalysisTask t = AnalysisMessages.decodeTask(taskJson);
        if (!allowedFiles.contains(normalize(Path.of(t.file())))) {
            throw new IllegalArgumentException("Archivo no permitido por la configuración local: " + t.file());
        }
        MonthPartitionWorker.Output out = worker.process(AnalysisMessages.toPartitionTask(t));
        return new Handled(t.analysisId(), t.taskId(), AnalysisMessages.encodeResult(t.analysisId(), out),
                out.rowsRead(), out.elapsedNanos() / 1_000_000);
    }

    private static Path normalize(Path p) {
        return p.toAbsolutePath().normalize();
    }
}
