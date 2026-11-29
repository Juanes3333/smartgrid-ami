package co.edu.icesi.smartgrid.analytics.app;

import co.edu.icesi.smartgrid.analytics.balance.CriticalityClassifier;
import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;
import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.YearMonth;
import java.util.List;
import java.util.Properties;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Flujo completo con fixtures SINTÉTICOS (src/test/resources/fixtures/synthetic). Las columnas usan los
 * nombres del R12 del PDF solo como ejemplo; no representan el esquema real del dataset.
 */
class EndToEndSyntheticTest {

    private static final double EPS = 1e-6;

    private static Properties props(Path out) {
        Properties p = new Properties();
        p.setProperty("readings.paths", ".");
        p.setProperty("readings.glob", "readings_*.csv");
        p.setProperty("readings.column.device", "meter_id");
        p.setProperty("readings.column.timestamp", "timestamp");
        p.setProperty("readings.column.energy", "cumulative_kwh");
        p.setProperty("readings.energy.unit", "KWH");
        p.setProperty("readings.energy.semantics", "CUMULATIVE");
        p.setProperty("time.zone", "UTC");
        p.setProperty("topology.relations", "smart,macro,trafo");
        p.setProperty("topology.smart.file", "topology.csv");
        p.setProperty("topology.smart.kind", "METER_TO_TRANSFORMER");
        p.setProperty("topology.smart.column.child", "meter_id");
        p.setProperty("topology.smart.column.parent", "transformer_id");
        p.setProperty("topology.smart.filter.column", "device_type");
        p.setProperty("topology.smart.filter.value", "SMART");
        p.setProperty("topology.macro.file", "topology.csv");
        p.setProperty("topology.macro.kind", "MACRO_TO_TRANSFORMER");
        p.setProperty("topology.macro.column.child", "meter_id");
        p.setProperty("topology.macro.column.parent", "transformer_id");
        p.setProperty("topology.macro.filter.column", "device_type");
        p.setProperty("topology.macro.filter.value", "MACRO");
        p.setProperty("topology.trafo.file", "topology.csv");
        p.setProperty("topology.trafo.kind", "TRANSFORMER_TO_CIRCUIT");
        p.setProperty("topology.trafo.column.child", "transformer_id");
        p.setProperty("topology.trafo.column.parent", "circuit_id");
        p.setProperty("criticality.thresholdPct", "30");          // SOLO PRUEBA
        p.setProperty("criticality.minConsecutiveMonths", "2");   // SOLO PRUEBA
        p.setProperty("output.dir", out.toString());
        return p;
    }

    private static Path fixtures() throws Exception {
        return Path.of(EndToEndSyntheticTest.class.getResource("/fixtures/synthetic/topology.csv").toURI()).getParent();
    }

    private static MonthlyBalance find(List<MonthlyBalance> l, String id, int month) {
        return l.stream().filter(b -> b.entityId().equals(id) && b.month().equals(YearMonth.of(2025, month)))
                .findFirst().orElseThrow();
    }

    @Test
    void computesExpectedBalancesFromCsv(@TempDir Path out) throws Exception {
        AnalysisConfig cfg = AnalysisConfig.from(props(out), fixtures());
        EnergyLossAnalysisService.Result r = new EnergyLossAnalysisService().run(cfg, null);

        assertEquals(2, r.filesRead());
        assertEquals(List.of(YearMonth.of(2025, 1), YearMonth.of(2025, 2)), r.months());

        MonthlyBalance t1Jan = find(r.transformerMonthly(), "T1", 1);
        assertEquals(100, t1Jan.macroKwh(), EPS);
        assertEquals(85, t1Jan.metersKwh(), EPS);
        assertEquals(15, t1Jan.lossPct(), EPS);
        assertEquals(35.0 / 120 * 100, find(r.transformerMonthly(), "T1", 2).lossPct(), EPS);
        assertEquals(0, find(r.transformerMonthly(), "T2", 1).lossPct(), EPS);
        assertEquals(40, find(r.transformerMonthly(), "T3", 1).lossPct(), EPS);

        assertEquals(10, find(r.circuitMonthly(), "C1", 1).lossPct(), EPS);
        assertEquals(37.0 / 170 * 100, find(r.circuitMonthly(), "C1", 2).lossPct(), EPS);

        CriticalityClassifier.Summary top = r.transformerSummary().get(0);
        assertEquals("T3", top.entityId());
        assertTrue(top.critical());
        assertFalse(r.transformerSummary().stream().filter(s -> s.entityId().equals("T1")).findFirst().orElseThrow().critical());
        assertEquals("C2", r.circuitSummary().get(0).entityId());

        assertEquals(Set.of("m9"), r.devicesNotInTopology());
        assertEquals(1, r.quality().count(AnomalyType.DUPLICATE_READING));
        assertEquals(1, r.quality().count(AnomalyType.UNPARSEABLE_ROW));
    }

    @Test
    void runnerWritesAllOutputs(@TempDir Path tmp) throws Exception {
        Path cfgFile = tmp.resolve("cfg.properties");
        Properties p = props(tmp.resolve("out"));
        p.setProperty("readings.paths", fixtures().toString());
        p.setProperty("topology.smart.file", fixtures().resolve("topology.csv").toString());
        p.setProperty("topology.macro.file", fixtures().resolve("topology.csv").toString());
        p.setProperty("topology.trafo.file", fixtures().resolve("topology.csv").toString());
        try (var w = Files.newBufferedWriter(cfgFile)) {
            p.store(w, "test");
        }
        R7AnalysisRunner.main(new String[]{cfgFile.toString()});
        for (String f : List.of("transformer_monthly.csv", "circuit_monthly.csv", "transformer_summary.csv",
                "circuit_summary.csv", "data_quality.txt", "run_metadata.properties")) {
            assertTrue(Files.size(tmp.resolve("out").resolve(f)) > 0, f);
        }
        List<String> lines = Files.readAllLines(tmp.resolve("out/transformer_summary.csv"));
        assertTrue(lines.get(1).startsWith("1,TRANSFORMER,T3,C2,2,"), lines.get(1));
    }
}
