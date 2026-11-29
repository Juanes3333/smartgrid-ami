package co.edu.icesi.smartgrid.analytics.app;

import co.edu.icesi.smartgrid.analytics.domain.CounterDecreasePolicy;
import co.edu.icesi.smartgrid.analytics.domain.EnergySemantics;
import co.edu.icesi.smartgrid.analytics.io.ReadingCsvSource;
import co.edu.icesi.smartgrid.analytics.io.TopologyCsvLoader;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Properties;

/**
 * Configuración del análisis R7 leída de un archivo .properties. Ver config/r7-analysis.example.properties.
 * Ningún nombre de columna tiene valor por defecto: deben venir del dataset real.
 */
public record AnalysisConfig(List<Path> readingPaths,
                             String readingGlob,
                             char readingDelimiter,
                             boolean readingHeader,
                             ReadingCsvSource.Columns readingColumns,
                             int[] readingIndexes,
                             String timestampFormat,
                             ZoneId zone,
                             double energyToKwh,
                             EnergySemantics semantics,
                             CounterDecreasePolicy decreasePolicy,
                             Duration maxGap,
                             long maxRows,
                             List<TopologyCsvLoader.Relation> topology,
                             List<YearMonth> months,
                             Double criticalThresholdPct,
                             int minConsecutiveMonths,
                             Path outputDir,
                             long progressEveryRows,
                             Properties raw) {

    public static AnalysisConfig load(Path file) throws IOException {
        Properties p = new Properties();
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            p.load(r);
        }
        return from(p, file.toAbsolutePath().getParent());
    }

    public static AnalysisConfig from(Properties p, Path baseDir) {
        List<Path> paths = new ArrayList<>();
        for (String s : req(p, "readings.paths").split(",")) paths.add(resolve(baseDir, s.trim()));

        boolean header = Boolean.parseBoolean(p.getProperty("readings.header", "true"));
        ReadingCsvSource.Columns cols = null;
        int[] idx = null;
        if (header) {
            cols = new ReadingCsvSource.Columns(req(p, "readings.column.device"),
                    req(p, "readings.column.timestamp"), req(p, "readings.column.energy"));
        } else {
            idx = new int[]{Integer.parseInt(req(p, "readings.index.device")),
                    Integer.parseInt(req(p, "readings.index.timestamp")),
                    Integer.parseInt(req(p, "readings.index.energy"))};
        }

        String unit = req(p, "readings.energy.unit").trim().toUpperCase();
        double toKwh = switch (unit) {
            case "KWH" -> 1.0;
            case "WH" -> 0.001;
            default -> throw new IllegalArgumentException("readings.energy.unit debe ser KWH o WH: " + unit);
        };

        List<TopologyCsvLoader.Relation> rels = new ArrayList<>();
        for (String name : req(p, "topology.relations").split(",")) {
            String k = "topology." + name.trim() + ".";
            String fc = blankToNull(p.getProperty(k + "filter.column"));
            rels.add(new TopologyCsvLoader.Relation(
                    resolve(baseDir, req(p, k + "file")),
                    TopologyCsvLoader.Kind.valueOf(req(p, k + "kind").trim()),
                    delim(p.getProperty(k + "delimiter", ",")),
                    req(p, k + "column.child"),
                    req(p, k + "column.parent"),
                    fc,
                    fc == null ? null : req(p, k + "filter.value")));
        }

        List<YearMonth> months = new ArrayList<>();
        String m = blankToNull(p.getProperty("analysis.months"));
        if (m != null) Arrays.stream(m.split(",")).map(String::trim).map(YearMonth::parse).forEach(months::add);

        String thr = blankToNull(p.getProperty("criticality.thresholdPct"));
        String gap = blankToNull(p.getProperty("readings.maxGap"));

        return new AnalysisConfig(paths,
                p.getProperty("readings.glob", "*.csv"),
                delim(p.getProperty("readings.delimiter", ",")),
                header, cols, idx,
                p.getProperty("readings.timestamp.format", "ISO"),
                ZoneId.of(req(p, "time.zone")),
                toKwh,
                EnergySemantics.valueOf(req(p, "readings.energy.semantics").trim()),
                CounterDecreasePolicy.valueOf(p.getProperty("readings.counter.decrease", "SKIP_INTERVAL").trim()),
                gap == null ? null : Duration.parse(gap),
                Long.parseLong(p.getProperty("readings.maxRows", "0")),
                rels, months,
                thr == null ? null : Double.valueOf(thr),
                Integer.parseInt(p.getProperty("criticality.minConsecutiveMonths", "1")),
                resolve(baseDir, p.getProperty("output.dir", "r7-output")),
                Long.parseLong(p.getProperty("progress.everyRows", "10000000")),
                p);
    }

    private static String req(Properties p, String key) {
        String v = blankToNull(p.getProperty(key));
        if (v == null) throw new IllegalArgumentException("Falta la propiedad obligatoria: " + key);
        return v;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s;
    }

    private static char delim(String s) {
        if (s.equals("\\t") || s.equalsIgnoreCase("TAB")) return '\t';
        if (s.length() != 1) throw new IllegalArgumentException("Delimitador inválido: '" + s + "'");
        return s.charAt(0);
    }

    private static Path resolve(Path base, String s) {
        Path p = Path.of(s);
        return p.isAbsolute() || base == null ? p : base.resolve(p).normalize();
    }
}
