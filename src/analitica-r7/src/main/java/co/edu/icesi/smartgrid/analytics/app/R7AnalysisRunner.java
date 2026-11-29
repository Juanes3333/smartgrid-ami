package co.edu.icesi.smartgrid.analytics.app;

import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import co.edu.icesi.smartgrid.analytics.io.ResultCsvWriter;

import java.io.BufferedWriter;
import java.io.IOException;
import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.TreeMap;

/**
 * Ejecución por línea de comandos del análisis R7 (secuencial, un proceso).
 *
 * <pre>java -Xmx4g -jar analitica-r7.jar config.properties</pre>
 *
 * Escribe en output.dir: transformer_monthly.csv, circuit_monthly.csv, transformer_summary.csv,
 * circuit_summary.csv, data_quality.txt y run_metadata.properties (tiempos y recursos medidos).
 */
public final class R7AnalysisRunner {

    public static void main(String[] args) throws Exception {
        boolean byMonth = args.length == 2 && args[1].equals("--partition=month");
        if (args.length < 1 || args.length > 2 || (args.length == 2 && !byMonth)) {
            System.err.println("Uso: java -jar analitica-r7.jar <config.properties> [--partition=month]");
            System.exit(2);
        }
        run(Path.of(args[0]), byMonth, "analitica-r7 (R7AnalysisRunner)");
    }

    /**
     * Ejecuta el análisis y escribe en output.dir los CSV, data_quality.txt y run_metadata.properties.
     * Lo usan esta CLI y el monolito ({@code MonolithMain r7 <config>}); {@code entryPoint} queda en los metadatos.
     */
    public static EnergyLossAnalysisService.Result run(Path config, boolean byMonth, String entryPoint)
            throws IOException {
        AnalysisConfig cfg = AnalysisConfig.load(config);
        Files.createDirectories(cfg.outputDir());

        Instant start = Instant.now();
        long t0 = System.nanoTime();
        long cpu0 = processCpuNanos();
        EnergyLossAnalysisService service = new EnergyLossAnalysisService();
        EnergyLossAnalysisService.Result r;
        Map<String, Long> taskMillis = Map.of();
        if (byMonth) {
            EnergyLossAnalysisService.PartitionedRun pr = service.runPartitionedByMonth(cfg,
                    msg -> System.err.printf("[R7] %s (%.1f s acumulados)%n", msg, (System.nanoTime() - t0) / 1e9));
            r = pr.result();
            taskMillis = pr.taskMillis();
        } else {
            r = service.run(cfg, rows ->
                    System.err.printf("[R7] %,d lecturas procesadas (%.1f s)%n", rows, (System.nanoTime() - t0) / 1e9));
        }
        long tProcessed = System.nanoTime();
        Map<String, String> extra = new TreeMap<>();
        taskMillis.forEach((id, ms) -> extra.put("task." + id + ".ms", String.valueOf(ms)));
        writeResults(cfg, config, r, byMonth ? "partition=month (tareas en secuencia, un proceso)" : "sequential",
                entryPoint, extra, start, t0, tProcessed, cpu0);
        return r;
    }

    /**
     * Escribe los 4 CSV, data_quality.txt y run_metadata.properties. {@code t0}/{@code cpu0} son el inicio de
     * la medición; {@code extra} se agrega a los metadatos (p. ej. tiempos por tarea o datos del distribuido).
     */
    public static void writeResults(AnalysisConfig cfg, Path config, EnergyLossAnalysisService.Result r,
                                    String runMode, String entryPoint, Map<String, String> extra,
                                    Instant start, long t0, long tProcessed, long cpu0) throws IOException {
        Files.createDirectories(cfg.outputDir());
        ResultCsvWriter w = new ResultCsvWriter();
        w.writeMonthly(cfg.outputDir().resolve("transformer_monthly.csv"), r.transformerMonthly());
        w.writeMonthly(cfg.outputDir().resolve("circuit_monthly.csv"), r.circuitMonthly());
        w.writeSummary(cfg.outputDir().resolve("transformer_summary.csv"), r.transformerSummary());
        w.writeSummary(cfg.outputDir().resolve("circuit_summary.csv"), r.circuitSummary());
        writeQuality(cfg.outputDir().resolve("data_quality.txt"), r);
        long t1 = System.nanoTime();

        Map<String, String> meta = new TreeMap<>();
        meta.put("run.start", start.toString());
        meta.put("run.entryPoint", entryPoint);
        meta.put("run.mode", runMode);
        meta.putAll(extra);
        meta.put("run.host", InetAddress.getLocalHost().getHostName());
        meta.put("run.java.version", System.getProperty("java.version"));
        meta.put("run.jvm.maxHeapBytes", String.valueOf(Runtime.getRuntime().maxMemory()));
        meta.put("run.availableProcessors", String.valueOf(Runtime.getRuntime().availableProcessors()));
        meta.put("run.config", config.toAbsolutePath().toString());
        meta.put("time.processingMs", String.valueOf((tProcessed - t0) / 1_000_000));
        meta.put("time.totalMs", String.valueOf((t1 - t0) / 1_000_000));
        long cpu1 = processCpuNanos();
        meta.put("resources.processCpuMs", cpu0 < 0 || cpu1 < 0 ? "n/d" : String.valueOf((cpu1 - cpu0) / 1_000_000));
        meta.put("resources.peakHeapUsedBytes", String.valueOf(peakHeap()));
        long gcCount = 0, gcMs = 0;
        for (GarbageCollectorMXBean gc : ManagementFactory.getGarbageCollectorMXBeans()) {
            gcCount += Math.max(0, gc.getCollectionCount());
            gcMs += Math.max(0, gc.getCollectionTime());
        }
        meta.put("resources.gcCount", String.valueOf(gcCount));
        meta.put("resources.gcMs", String.valueOf(gcMs));
        meta.put("input.files", String.valueOf(r.filesRead()));
        meta.put("input.bytes", String.valueOf(r.bytesRead()));
        meta.put("input.rows", String.valueOf(r.rowsRead()));
        meta.put("input.readingsAccepted", String.valueOf(r.readingsAccepted()));
        meta.put("input.devicesWithReadings", String.valueOf(r.energy().devices().size()));
        meta.put("topology.transformers", String.valueOf(r.topology().transformers().size()));
        meta.put("topology.circuits", String.valueOf(r.topology().circuits().size()));
        meta.put("topology.macroMeters", String.valueOf(r.topology().macroCount()));
        meta.put("topology.smartMeters", String.valueOf(r.topology().smartMeterCount()));
        meta.put("analysis.months", r.months().toString());
        cfg.raw().forEach((k, v) -> meta.put("config." + k, String.valueOf(v)));
        try (BufferedWriter out = Files.newBufferedWriter(cfg.outputDir().resolve("run_metadata.properties"), StandardCharsets.UTF_8)) {
            for (Map.Entry<String, String> e : meta.entrySet()) out.write(e.getKey() + "=" + e.getValue().replace("\\", "/") + "\n");
        }

        System.out.printf("[R7] Archivos: %d | filas: %,d | lecturas aceptadas: %,d | dispositivos: %,d%n",
                r.filesRead(), r.rowsRead(), r.readingsAccepted(), r.energy().devices().size());
        System.out.printf("[R7] Transformadores: %d | circuitos: %d | meses: %s%n",
                r.topology().transformers().size(), r.topology().circuits().size(), r.months());
        System.out.printf("[R7] Tiempo procesamiento: %.2f s | total: %.2f s | heap pico: %.1f MB%n",
                (tProcessed - t0) / 1e9, (t1 - t0) / 1e9, peakHeap() / 1048576.0);
        System.out.println("[R7] Resultados en " + cfg.outputDir().toAbsolutePath());
    }

    private static void writeQuality(Path file, EnergyLossAnalysisService.Result r) throws IOException {
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write("# Reporte de calidad de datos R7\n");
            for (AnomalyType t : AnomalyType.values()) {
                w.write(t + "=" + r.quality().count(t) + "\n");
            }
            w.write("topology.rowsSkipped=" + r.topologyRowsSkipped() + "\n");
            w.write("topology.conflicts=" + r.topology().conflicts().size() + "\n");
            w.write("transformersWithoutCircuit=" + r.transformersWithoutCircuit().size() + "\n\n");
            for (AnomalyType t : AnomalyType.values()) {
                if (r.quality().samples(t).isEmpty()) continue;
                w.write("## Ejemplos " + t + "\n");
                for (String s : r.quality().samples(t)) w.write("  " + s + "\n");
            }
            if (!r.topology().conflicts().isEmpty()) {
                w.write("## Conflictos de topología (primeros 50)\n");
                r.topology().conflicts().stream().limit(50).forEach(s -> write(w, "  " + s + "\n"));
            }
            if (!r.transformersWithoutCircuit().isEmpty()) {
                w.write("## Transformadores sin circuito (primeros 50)\n");
                r.transformersWithoutCircuit().stream().limit(50).forEach(s -> write(w, "  " + s + "\n"));
            }
        }
    }

    private static void write(BufferedWriter w, String s) {
        try {
            w.write(s);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static long peakHeap() {
        long sum = 0;
        for (MemoryPoolMXBean p : ManagementFactory.getMemoryPoolMXBeans()) {
            if (p.getType() == MemoryType.HEAP && p.getPeakUsage() != null) sum += p.getPeakUsage().getUsed();
        }
        return sum;
    }

    /** CPU consumida por este proceso (ns), o -1 si la JVM no la expone. */
    public static long processCpuNanos() {
        if (ManagementFactory.getOperatingSystemMXBean() instanceof com.sun.management.OperatingSystemMXBean os) {
            return os.getProcessCpuTime();
        }
        return -1;
    }
}
