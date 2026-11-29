package co.edu.icesi.smartgrid.analytics.distributed;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;
import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import co.edu.icesi.smartgrid.analytics.io.MonthOffsetIndex;
import co.edu.icesi.smartgrid.analytics.io.TimestampParser;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.BufferedWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Partir el histórico por mes y unir los parciales debe dar el MISMO resultado que el procesamiento
 * secuencial. Datos SINTÉTICOS generados en la prueba, ordenados mes → dispositivo → tiempo como el dataset
 * real, con casos de frontera: intervalos que cruzan el cambio de mes, un dispositivo ausente un mes
 * completo, una disminución del contador y un dispositivo fuera de la topología.
 */
class PartitionedByMonthTest {

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final List<YearMonth> MONTHS = List.of(YearMonth.of(2025, 1), YearMonth.of(2025, 2),
            YearMonth.of(2025, 3), YearMonth.of(2025, 4));

    @TempDir
    Path dir;
    private AnalysisConfig cfg;

    @BeforeEach
    void setUp() throws Exception {
        Path topo = Path.of(getClass().getResource("/fixtures/synthetic/topology.csv").toURI());
        Files.copy(topo, dir.resolve("topology.csv"));
        writeReadings(dir.resolve("telemetria.csv"));
        cfg = AnalysisConfig.from(props(), dir);
    }

    /** Lecturas cada {@code stepHours} desde {@code firstHour}; acumulado creciente salvo los casos especiales. */
    private static void writeReadings(Path file) throws Exception {
        String[] devices = {"MAC1", "m1", "m2", "MAC2", "m3", "MAC3", "m4", "x9"};
        int[] stepHours = {2, 2, 3, 2, 5, 2, 7, 4};
        int[] firstHour = {0, 0, 1, 0, 2, 0, 3, 0};
        Random rnd = new Random(42);
        boolean reset = false;
        double[] counter = new double[devices.length];
        LocalDateTime[] next = new LocalDateTime[devices.length];
        for (int d = 0; d < devices.length; d++) {
            counter[d] = 1000 + 100 * d;
            next[d] = LocalDateTime.of(2025, 1, 1, firstHour[d], 0);
        }
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write("meter_id,transformer_id,timestamp,voltaje_rms,potencia_activa_kw,energia_acumulada_kwh,codigo_evento\n");
            for (YearMonth m : MONTHS) {
                LocalDateTime end = m.plusMonths(1).atDay(1).atStartOfDay();
                for (int d = 0; d < devices.length; d++) {
                    boolean absent = devices[d].equals("m2") && m.getMonthValue() == 2; // hueco de un mes entero
                    while (next[d].isBefore(end)) {
                        double inc = devices[d].startsWith("MAC") ? 3 + rnd.nextDouble() * 2 : 0.5 + rnd.nextDouble();
                        counter[d] += inc * stepHours[d];
                        if (devices[d].equals("m3") && !reset && !next[d].isBefore(LocalDateTime.of(2025, 3, 10, 0, 0))) {
                            counter[d] = 5; // disminución del contador (reinicio)
                            reset = true;
                        }
                        if (!absent) {
                            w.write(String.format(java.util.Locale.ROOT, "%s,T,%s,120.0,1.000,%.2f,NORMAL%n",
                                    devices[d], next[d].format(TS), counter[d]));
                        }
                        next[d] = next[d].plusHours(stepHours[d]);
                    }
                }
            }
        }
    }

    private static Properties props() {
        Properties p = new Properties();
        p.setProperty("readings.paths", "telemetria.csv");
        p.setProperty("readings.column.device", "meter_id");
        p.setProperty("readings.column.timestamp", "timestamp");
        p.setProperty("readings.column.energy", "energia_acumulada_kwh");
        p.setProperty("readings.energy.unit", "KWH");
        p.setProperty("readings.energy.semantics", "CUMULATIVE");
        p.setProperty("readings.counter.decrease", "SKIP_INTERVAL");
        p.setProperty("readings.timestamp.format", "ISO");
        p.setProperty("readings.maxGap", "PT12H");
        p.setProperty("time.zone", "UTC");
        p.setProperty("topology.relations", "smart,macro,trafo");
        for (String[] r : new String[][]{{"smart", "METER_TO_TRANSFORMER", "meter_id", "transformer_id", "SMART"},
                {"macro", "MACRO_TO_TRANSFORMER", "meter_id", "transformer_id", "MACRO"}}) {
            p.setProperty("topology." + r[0] + ".file", "topology.csv");
            p.setProperty("topology." + r[0] + ".kind", r[1]);
            p.setProperty("topology." + r[0] + ".column.child", r[2]);
            p.setProperty("topology." + r[0] + ".column.parent", r[3]);
            p.setProperty("topology." + r[0] + ".filter.column", "device_type");
            p.setProperty("topology." + r[0] + ".filter.value", r[4]);
        }
        p.setProperty("topology.trafo.file", "topology.csv");
        p.setProperty("topology.trafo.kind", "TRANSFORMER_TO_CIRCUIT");
        p.setProperty("topology.trafo.column.child", "transformer_id");
        p.setProperty("topology.trafo.column.parent", "circuit_id");
        p.setProperty("output.dir", "out");
        return p;
    }

    @Test
    void partitionedByMonthEqualsSequential() throws Exception {
        EnergyLossAnalysisService service = new EnergyLossAnalysisService();
        EnergyLossAnalysisService.Result seq = service.run(cfg, null);
        EnergyLossAnalysisService.PartitionedRun par = service.runPartitionedByMonth(cfg, null);
        EnergyLossAnalysisService.Result p = par.result();

        assertEquals(4, par.tasks());
        assertEquals(seq.rowsRead(), p.rowsRead());
        assertEquals(seq.readingsAccepted(), p.readingsAccepted());
        assertEquals(seq.energy().devices(), p.energy().devices());
        assertEquals(seq.energy().months(), p.energy().months());
        for (String d : seq.energy().devices()) {
            assertEquals(seq.energy().readingCount(d), p.energy().readingCount(d), d);
            for (YearMonth m : seq.energy().months()) {
                assertEquals(seq.energy().get(d, m).isPresent(), p.energy().get(d, m).isPresent(), d + " " + m);
                if (seq.energy().get(d, m).isPresent()) {
                    assertEquals(seq.energy().get(d, m).getAsDouble(), p.energy().get(d, m).getAsDouble(), 1e-9, d + " " + m);
                }
            }
        }
        for (AnomalyType t : AnomalyType.values()) {
            assertEquals(seq.quality().count(t), p.quality().count(t), t.name());
        }
        // Los casos de frontera ocurrieron de verdad en los datos de prueba.
        assertTrue(seq.quality().count(AnomalyType.LONG_GAP) > 0);
        assertTrue(seq.quality().count(AnomalyType.COUNTER_DECREASE) > 0);
        assertTrue(seq.quality().count(AnomalyType.DEVICE_NOT_IN_TOPOLOGY) > 0);
        assertTrue(seq.energy().get("m2", YearMonth.of(2025, 2)).isPresent(), "el hueco de febrero se prorratea");

        assertBalancesEqual(seq.transformerMonthly(), p.transformerMonthly());
        assertBalancesEqual(seq.circuitMonthly(), p.circuitMonthly());
    }

    private static void assertBalancesEqual(List<MonthlyBalance> a, List<MonthlyBalance> b) {
        assertEquals(a.size(), b.size());
        for (int i = 0; i < a.size(); i++) {
            MonthlyBalance x = a.get(i), y = b.get(i);
            assertEquals(x.entityId(), y.entityId());
            assertEquals(x.month(), y.month());
            assertEquals(x.flags(), y.flags());
            if (x.lossPct() == null) assertEquals(null, y.lossPct());
            else assertEquals(x.lossPct(), y.lossPct(), 1e-9);
        }
    }

    @Test
    void monthRangesCoverTheFileWithoutOverlap() throws Exception {
        Path f = dir.resolve("telemetria.csv");
        int ts = MonthOffsetIndex.timestampColumnFromHeader(f, ',', "timestamp");
        MonthOffsetIndex idx = new MonthOffsetIndex(f, ',', ts, new TimestampParser("ISO", ZoneOffset.UTC), ZoneOffset.UTC);
        assertEquals(MONTHS, idx.monthSpan(true));
        Map<YearMonth, MonthOffsetIndex.Range> r = idx.ranges(MONTHS, true);
        long headerEnd = Files.readAllLines(f).get(0).length() + 1;
        assertEquals(headerEnd, r.get(MONTHS.get(0)).start());
        for (int i = 1; i < MONTHS.size(); i++) {
            assertEquals(r.get(MONTHS.get(i - 1)).end(), r.get(MONTHS.get(i)).start());
        }
        assertEquals(Files.size(f), r.get(MONTHS.get(MONTHS.size() - 1)).end());
        // Un mes que no está en el archivo queda vacío.
        assertEquals(0, idx.ranges(List.of(YearMonth.of(2025, 9)), true).get(YearMonth.of(2025, 9)).length());
    }

    @Test
    void aggregatorIgnoresRepeatedResultsAndRefusesIncompleteMerge() throws Exception {
        List<MonthPartitionTask> tasks = new MonthPartitionPlanner().plan(cfg);
        PartitionResultAggregator agg = new PartitionResultAggregator(cfg, tasks);
        MonthPartitionWorker worker = new MonthPartitionWorker(cfg);
        List<MonthPartitionWorker.Output> outs = new ArrayList<>();
        for (MonthPartitionTask t : tasks) outs.add(worker.process(t));

        // Llegan desordenados y uno repetido (entrega "al menos una vez").
        assertTrue(agg.offer(outs.get(2)));
        assertFalse(agg.offer(outs.get(2)));
        assertThrows(IllegalStateException.class, agg::merge);
        assertTrue(agg.offer(outs.get(0)));
        assertTrue(agg.offer(outs.get(3)));
        assertFalse(agg.isComplete());
        assertTrue(agg.offer(outs.get(1)));
        assertTrue(agg.isComplete());
        assertEquals(1, agg.duplicatesIgnored());

        EnergyLossAnalysisService.Result seq = new EnergyLossAnalysisService().run(cfg, null);
        PartitionResultAggregator.Merged m = agg.merge();
        for (String d : seq.energy().devices()) {
            for (YearMonth mo : MONTHS) {
                assertEquals(seq.energy().get(d, mo).orElse(-1), m.energy().get(d, mo).orElse(-1), 1e-9, d + " " + mo);
            }
        }
        assertEquals(0, m.quality().count(AnomalyType.OUTSIDE_PARTITION));
    }
}
