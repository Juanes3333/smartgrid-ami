package co.edu.icesi.smartgrid.analytics.app;

import co.edu.icesi.smartgrid.analytics.balance.CriticalityClassifier;
import co.edu.icesi.smartgrid.analytics.balance.EnergyBalanceCalculator;
import co.edu.icesi.smartgrid.analytics.balance.GridTopology;
import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionPlanner;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionTask;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionWorker;
import co.edu.icesi.smartgrid.analytics.distributed.PartitionResultAggregator;
import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import co.edu.icesi.smartgrid.analytics.domain.DataQualityReport;
import co.edu.icesi.smartgrid.analytics.energy.MonthlyEnergyAggregator;
import co.edu.icesi.smartgrid.analytics.energy.MonthlyEnergyTable;
import co.edu.icesi.smartgrid.analytics.io.ReadingCsvSource;
import co.edu.icesi.smartgrid.analytics.io.ReadingFiles;
import co.edu.icesi.smartgrid.analytics.io.TimestampParser;
import co.edu.icesi.smartgrid.analytics.io.TopologyCsvLoader;

import java.io.IOException;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Servicio analítico R7 como clase Java independiente (sin Ice ni contratos de red).
 *
 * <p>PROVISIONAL: es el punto de entrada que el monolito invocaría directamente y que la arquitectura
 * distribuida expondría mediante el contrato que definan Persona 1 y Persona 3 (ver docs/coordinacion/BLOCKERS_PERSONA2.md).
 * Procesa de forma secuencial, en un solo hilo.
 */
public final class EnergyLossAnalysisService {

    public record Result(GridTopology topology,
                         MonthlyEnergyTable energy,
                         List<YearMonth> months,
                         List<MonthlyBalance> transformerMonthly,
                         List<MonthlyBalance> circuitMonthly,
                         List<CriticalityClassifier.Summary> transformerSummary,
                         List<CriticalityClassifier.Summary> circuitSummary,
                         Set<String> devicesNotInTopology,
                         Set<String> transformersWithoutCircuit,
                         DataQualityReport quality,
                         long topologyRowsSkipped,
                         long rowsRead,
                         long readingsAccepted,
                         long bytesRead,
                         int filesRead) {
    }

    public Result run(AnalysisConfig cfg, LongConsumer progress) throws IOException {
        // 1. Topología
        GridTopology topology = new GridTopology();
        TopologyCsvLoader loader = new TopologyCsvLoader();
        long skipped = 0;
        for (TopologyCsvLoader.Relation r : cfg.topology()) skipped += loader.load(r, topology);

        // 2. Lecturas en streaming -> energía mensual por dispositivo
        DataQualityReport quality = new DataQualityReport();
        MonthlyEnergyAggregator agg = new MonthlyEnergyAggregator(cfg.semantics(), cfg.decreasePolicy(),
                cfg.zone(), cfg.maxGap(), quality);
        ReadingCsvSource source = new ReadingCsvSource(cfg.readingDelimiter(), cfg.readingHeader(),
                cfg.readingColumns(), cfg.readingIndexes(), new TimestampParser(cfg.timestampFormat(), cfg.zone()),
                cfg.energyToKwh(), cfg.maxRows(), quality);
        List<Path> files = ReadingFiles.resolve(cfg.readingPaths(), cfg.readingGlob());
        long every = Math.max(1, cfg.progressEveryRows());
        long[] n = {0};
        source.stream(files, r -> {
            agg.accept(r);
            if (++n[0] % every == 0 && progress != null) progress.accept(n[0]);
        });
        MonthlyEnergyTable energy = agg.result();

        // 3. Balance
        return analyze(topology, energy, cfg.months(), cfg.criticalThresholdPct(), cfg.minConsecutiveMonths(),
                quality, skipped, source.rowsRead(), agg.acceptedReadings(), source.bytesRead(), source.filesRead());
    }

    /** Ejecución partida por mes: tareas, resultados por tarea y tiempos. */
    public record PartitionedRun(Result result, Map<String, Long> taskMillis, int tasks) {
    }

    /**
     * Mismo análisis, pero dividido en una tarea por mes (DP-06) y unido con {@link PartitionResultAggregator}.
     * Aquí las tareas se ejecutan <b>una tras otra en este proceso</b>: sirve para verificar que partir y unir
     * da el mismo resultado que {@link #run} y para medir el costo de cada tarea. En el distribuido, cada tarea
     * la ejecuta un {@code EnergyAnalysisWorker} distinto, recibiéndola por cola.
     */
    public PartitionedRun runPartitionedByMonth(AnalysisConfig cfg, Consumer<String> log) throws IOException {
        GridTopology topology = new GridTopology();
        TopologyCsvLoader loader = new TopologyCsvLoader();
        long skipped = 0;
        for (TopologyCsvLoader.Relation r : cfg.topology()) skipped += loader.load(r, topology);

        List<MonthPartitionTask> tasks = new MonthPartitionPlanner().plan(cfg);
        PartitionResultAggregator aggregator = new PartitionResultAggregator(cfg, tasks);
        MonthPartitionWorker worker = new MonthPartitionWorker(cfg);
        for (MonthPartitionTask t : tasks) {
            MonthPartitionWorker.Output out = worker.process(t);
            aggregator.offer(out);
            if (log != null) {
                log.accept(String.format("tarea %s: %,d filas, %,d bytes, %.1f s", t.taskId(), out.rowsRead(),
                        out.bytesRead(), out.elapsedNanos() / 1e9));
            }
        }
        PartitionResultAggregator.Merged m = aggregator.merge();
        Result r = analyze(topology, m.energy(), cfg.months(), cfg.criticalThresholdPct(), cfg.minConsecutiveMonths(),
                m.quality(), skipped, m.rowsRead(), m.readingsAccepted(), m.bytesRead(), m.tasks());
        return new PartitionedRun(r, m.taskMillis(), m.tasks());
    }

    /**
     * Balance a partir de los parciales ya unidos por {@link PartitionResultAggregator}: lo usa el
     * {@code ResultAggregator} del distribuido cuando las tareas llegaron por cola. Carga la topología de la
     * configuración y aplica el mismo cálculo que {@link #run}.
     */
    public Result analyzeMerged(AnalysisConfig cfg, PartitionResultAggregator.Merged m) throws IOException {
        GridTopology topology = new GridTopology();
        TopologyCsvLoader loader = new TopologyCsvLoader();
        long skipped = 0;
        for (TopologyCsvLoader.Relation r : cfg.topology()) skipped += loader.load(r, topology);
        return analyze(topology, m.energy(), cfg.months(), cfg.criticalThresholdPct(), cfg.minConsecutiveMonths(),
                m.quality(), skipped, m.rowsRead(), m.readingsAccepted(), m.bytesRead(), m.tasks());
    }

    /** Parte puramente de cálculo, reutilizable si las lecturas llegan por otra vía (BD, servicio, etc.). */
    public Result analyze(GridTopology topology, MonthlyEnergyTable energy, Collection<YearMonth> requestedMonths,
                          Double thresholdPct, int minConsecutiveMonths, DataQualityReport quality,
                          long topologyRowsSkipped, long rowsRead, long accepted, long bytes, int files) {
        List<YearMonth> months = requestedMonths == null || requestedMonths.isEmpty()
                ? new ArrayList<>(energy.months()) : new ArrayList<>(requestedMonths);
        EnergyBalanceCalculator calc = new EnergyBalanceCalculator();
        List<MonthlyBalance> tb = calc.transformerBalances(topology, energy, months);
        List<MonthlyBalance> cb = calc.circuitBalances(topology, tb);
        CriticalityClassifier cls = new CriticalityClassifier(thresholdPct, minConsecutiveMonths);
        Set<String> orphans = calc.devicesNotInTopology(topology, energy);
        for (String d : orphans) quality.record(AnomalyType.DEVICE_NOT_IN_TOPOLOGY, d);
        return new Result(topology, energy, months, tb, cb, cls.summarize(tb), cls.summarize(cb), orphans,
                calc.transformersWithoutCircuit(topology), quality, topologyRowsSkipped, rowsRead, accepted, bytes, files);
    }
}
