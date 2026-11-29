package co.edu.icesi.smartgrid.analytics.distributed;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.io.MonthOffsetIndex;
import co.edu.icesi.smartgrid.analytics.io.ReadingFiles;
import co.edu.icesi.smartgrid.analytics.io.TimestampParser;

import java.io.IOException;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;

/**
 * Parte de la lógica del {@code EnergyAnalysisCoordinator}: divide el histórico en una tarea por mes y
 * archivo (DP-06, criterio de partición: por mes, porque el CSV está ordenado mes → dispositivo → tiempo).
 * Si {@code analysis.months} está vacío, toma los meses entre la primera y la última fila de cada archivo.
 */
public final class MonthPartitionPlanner {

    public List<MonthPartitionTask> plan(AnalysisConfig cfg) throws IOException {
        if (!cfg.readingHeader()) {
            throw new IllegalArgumentException("La partición por mes requiere encabezado (readings.header=true)");
        }
        List<MonthPartitionTask> tasks = new ArrayList<>();
        for (Path f : ReadingFiles.resolve(cfg.readingPaths(), cfg.readingGlob())) {
            int tsCol = MonthOffsetIndex.timestampColumnFromHeader(f, cfg.readingDelimiter(),
                    cfg.readingColumns().timestamp());
            MonthOffsetIndex index = new MonthOffsetIndex(f, cfg.readingDelimiter(), tsCol,
                    new TimestampParser(cfg.timestampFormat(), cfg.zone()), cfg.zone());
            List<YearMonth> months = cfg.months().isEmpty() ? index.monthSpan(true) : cfg.months();
            for (MonthOffsetIndex.Range r : index.ranges(months, true).values()) {
                if (r.length() > 0) {
                    tasks.add(new MonthPartitionTask(MonthPartitionTask.idFor(r.month(), f), r.month(), f,
                            r.start(), r.end()));
                }
            }
        }
        return tasks;
    }
}
