package co.edu.icesi.smartgrid.analytics.distributed;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import co.edu.icesi.smartgrid.analytics.domain.DataQualityReport;
import co.edu.icesi.smartgrid.analytics.energy.MonthlyEnergyAggregator;
import co.edu.icesi.smartgrid.analytics.energy.PartialEnergy;
import co.edu.icesi.smartgrid.analytics.io.ReadingCsvSource;
import co.edu.icesi.smartgrid.analytics.io.TimestampParser;

import java.io.IOException;
import java.time.YearMonth;

/**
 * Lógica del {@code EnergyAnalysisWorker} del Deployment: procesa una {@link MonthPartitionTask} y produce
 * un {@link PartialEnergy}. No sabe de colas ni de red; el adaptador de transporte (RabbitMQ, según
 * Persona 3) solo le entrega la tarea y publica el resultado.
 *
 * <p>Usa las mismas reglas que el procesamiento secuencial ({@link MonthlyEnergyAggregator}). Las filas cuyo
 * mes no es el de la tarea se descartan como {@link AnomalyType#OUTSIDE_PARTITION}.
 */
public final class MonthPartitionWorker {

    /** Resultado de una tarea: va en {@code AnalyticsResultQueue}. */
    public record Output(String taskId, YearMonth month, PartialEnergy partial, DataQualityReport quality,
                         long rowsRead, long bytesRead, long elapsedNanos) {
    }

    private final AnalysisConfig cfg;

    public MonthPartitionWorker(AnalysisConfig cfg) {
        this.cfg = cfg;
    }

    public Output process(MonthPartitionTask task) throws IOException {
        long t0 = System.nanoTime();
        DataQualityReport quality = new DataQualityReport();
        MonthlyEnergyAggregator agg = new MonthlyEnergyAggregator(cfg.semantics(), cfg.decreasePolicy(),
                cfg.zone(), cfg.maxGap(), quality);
        ReadingCsvSource source = new ReadingCsvSource(cfg.readingDelimiter(), cfg.readingHeader(),
                cfg.readingColumns(), cfg.readingIndexes(), new TimestampParser(cfg.timestampFormat(), cfg.zone()),
                cfg.energyToKwh(), cfg.maxRows(), quality);
        YearMonth month = task.month();
        long monthStart = month.atDay(1).atStartOfDay(cfg.zone()).toInstant().getEpochSecond();
        long monthEnd = month.plusMonths(1).atDay(1).atStartOfDay(cfg.zone()).toInstant().getEpochSecond();
        source.streamRange(task.file(), task.startByte(), task.endByte(), r -> {
            long s = r.timestamp().getEpochSecond();
            if (s < monthStart || s >= monthEnd) {
                quality.record(AnomalyType.OUTSIDE_PARTITION, task.taskId() + " " + r);
                return;
            }
            agg.accept(r);
        });
        return new Output(task.taskId(), month, agg.partial(), quality, source.rowsRead(), source.bytesRead(),
                System.nanoTime() - t0);
    }
}
