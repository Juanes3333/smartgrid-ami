package co.edu.icesi.smartgrid.analytics.balance;

import co.edu.icesi.smartgrid.analytics.energy.MonthlyEnergyTable;
import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Datos sintéticos: NO son resultados del dataset oficial. */
class EnergyBalanceCalculatorTest {

    private static final YearMonth JAN = YearMonth.of(2025, 1);
    private static final YearMonth FEB = YearMonth.of(2025, 2);
    private static final double EPS = 1e-9;

    private final Map<String, TreeMap<YearMonth, Double>> energy = new HashMap<>();
    private final GridTopology topo = new GridTopology();
    private final EnergyBalanceCalculator calc = new EnergyBalanceCalculator();

    private void e(String device, YearMonth ym, double kwh) {
        energy.computeIfAbsent(device, k -> new TreeMap<>()).put(ym, kwh);
    }

    private MonthlyEnergyTable table() {
        return new MonthlyEnergyTable(energy, Map.of());
    }

    private MonthlyBalance single(String transformer, YearMonth ym) {
        return calc.transformerBalances(topo, table(), List.of(ym)).stream()
                .filter(b -> b.entityId().equals(transformer)).findFirst().orElseThrow();
    }

    private void transformer(String t, String circuit, String macro, String... meters) {
        topo.addTransformerToCircuit(t, circuit);
        if (macro != null) topo.addMacroMeter(macro, t);
        for (String m : meters) topo.addSmartMeter(m, t);
    }

    @Test
    void positiveLoss() {
        transformer("T1", "C1", "MAC1", "m1", "m2");
        e("MAC1", JAN, 100); e("m1", JAN, 40); e("m2", JAN, 45);
        MonthlyBalance b = single("T1", JAN);
        assertEquals(15.0, b.lossKwh(), EPS);
        assertEquals(15.0, b.lossPct(), EPS);
        assertTrue(b.flags().isEmpty());
    }

    @Test
    void zeroLoss() {
        transformer("T1", "C1", "MAC1", "m1");
        e("MAC1", JAN, 50); e("m1", JAN, 50);
        MonthlyBalance b = single("T1", JAN);
        assertEquals(0.0, b.lossKwh(), EPS);
        assertEquals(0.0, b.lossPct(), EPS);
    }

    @Test
    void metersExceedMacroGivesNegativeLossFlagged() {
        transformer("T1", "C1", "MAC1", "m1");
        e("MAC1", JAN, 50); e("m1", JAN, 60);
        MonthlyBalance b = single("T1", JAN);
        assertEquals(-10.0, b.lossKwh(), EPS);
        assertEquals(-20.0, b.lossPct(), EPS);
        assertTrue(b.flags().contains(BalanceFlag.NEGATIVE_LOSS));
    }

    @Test
    void macroZeroGivesNoPercentage() {
        transformer("T1", "C1", "MAC1", "m1");
        e("MAC1", JAN, 0); e("m1", JAN, 3);
        MonthlyBalance b = single("T1", JAN);
        assertNull(b.lossPct());
        assertEquals(-3.0, b.lossKwh(), EPS);
        assertTrue(b.flags().contains(BalanceFlag.MACRO_NON_POSITIVE));
    }

    @Test
    void macroWithoutDataForMonth() {
        transformer("T1", "C1", "MAC1", "m1");
        e("MAC1", FEB, 10); e("m1", JAN, 3);
        MonthlyBalance b = single("T1", JAN);
        assertNull(b.macroKwh());
        assertNull(b.lossKwh());
        assertNull(b.lossPct());
        assertTrue(b.flags().contains(BalanceFlag.MACRO_MISSING));
    }

    @Test
    void missingMeterDataIsFlagged() {
        transformer("T1", "C1", "MAC1", "m1", "m2");
        e("MAC1", JAN, 100); e("m1", JAN, 40);
        MonthlyBalance b = single("T1", JAN);
        assertEquals(1, b.metersWithData());
        assertEquals(2, b.metersExpected());
        assertTrue(b.flags().contains(BalanceFlag.METERS_MISSING_DATA));
    }

    @Test
    void transformerWithoutMeters() {
        transformer("T1", "C1", "MAC1");
        e("MAC1", JAN, 30);
        MonthlyBalance b = single("T1", JAN);
        assertEquals(100.0, b.lossPct(), EPS);
        assertTrue(b.flags().contains(BalanceFlag.NO_METERS_IN_TOPOLOGY));
    }

    @Test
    void meterWithoutTransformerIsReported() {
        transformer("T1", "C1", "MAC1", "m1");
        e("MAC1", JAN, 10); e("m1", JAN, 5); e("ghost", JAN, 7);
        assertEquals(Set.of("ghost"), calc.devicesNotInTopology(topo, table()));
        assertEquals(5.0, single("T1", JAN).lossKwh(), EPS); // ghost no afecta el balance
    }

    @Test
    void circuitAggregatesOnlyComputableTransformers() {
        transformer("T1", "C1", "MAC1", "m1");
        transformer("T2", "C1", "MAC2", "m2");
        transformer("T3", "C1", "MAC3", "m3");
        e("MAC1", JAN, 100); e("m1", JAN, 90);
        e("MAC2", JAN, 100); e("m2", JAN, 70);
        e("m3", JAN, 5); // T3 sin macro ese mes -> excluido
        List<MonthlyBalance> tb = calc.transformerBalances(topo, table(), List.of(JAN));
        MonthlyBalance c = calc.circuitBalances(topo, tb).get(0);
        assertEquals("C1", c.entityId());
        assertEquals(200.0, c.macroKwh(), EPS);
        assertEquals(160.0, c.metersKwh(), EPS);
        assertEquals(20.0, c.lossPct(), EPS);
        assertEquals(2, c.metersWithData());
        assertEquals(3, c.metersExpected());
        assertTrue(c.flags().contains(BalanceFlag.INCOMPLETE_TRANSFORMERS));
    }

    @Test
    void topologyConflictKeepsFirstAndIsReported() {
        topo.addSmartMeter("m1", "T1");
        topo.addSmartMeter("m1", "T2");
        assertEquals(List.of("m1"), topo.metersOf("T1"));
        assertTrue(topo.metersOf("T2").isEmpty());
        assertEquals(1, topo.conflicts().size());
    }

    @Test
    void rankingPutsHighestLossFirstAndUncomputableLast() {
        transformer("T1", "C1", "MAC1", "m1");
        transformer("T2", "C1", "MAC2", "m2");
        transformer("T3", "C1", null, "m3");
        e("MAC1", JAN, 100); e("m1", JAN, 95);
        e("MAC2", JAN, 100); e("m2", JAN, 60);
        e("m3", JAN, 1);
        List<MonthlyBalance> tb = new java.util.ArrayList<>(calc.transformerBalances(topo, table(), List.of(JAN)));
        tb.sort(EnergyBalanceCalculator.BY_LOSS_PCT_DESC);
        assertEquals(List.of("T2", "T1", "T3"), tb.stream().map(MonthlyBalance::entityId).toList());
    }
}
