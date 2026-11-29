package co.edu.icesi.smartgrid.analytics.balance;

import org.junit.jupiter.api.Test;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Umbrales usados aquí son solo de prueba; el umbral oficial está PENDIENTE. */
class CriticalityClassifierTest {

    private static MonthlyBalance b(String id, int month, double macro, double meters) {
        double loss = macro - meters;
        return new MonthlyBalance(MonthlyBalance.Level.TRANSFORMER, id, "C1", YearMonth.of(2025, month),
                macro, meters, 1, 1, loss, loss / macro * 100, Set.of());
    }

    private static List<MonthlyBalance> series(String id, double... pcts) {
        List<MonthlyBalance> l = new ArrayList<>();
        for (int i = 0; i < pcts.length; i++) l.add(b(id, i + 1, 100, 100 - pcts[i]));
        return l;
    }

    @Test
    void withoutThresholdOnlyRanks() {
        List<MonthlyBalance> all = new ArrayList<>(series("T1", 5, 5));
        all.addAll(series("T2", 30, 30));
        List<CriticalityClassifier.Summary> s = new CriticalityClassifier(null, 1).summarize(all);
        assertEquals("T2", s.get(0).entityId());
        assertEquals(30.0, s.get(0).annualLossPct(), 1e-9);
        assertNull(s.get(0).critical());
    }

    @Test
    void criticalRequiresConsecutiveMonths() {
        List<MonthlyBalance> all = new ArrayList<>(series("T1", 20, 5, 20, 5, 20)); // nunca 2 seguidos
        all.addAll(series("T2", 5, 20, 25, 30, 5));                                    // 3 seguidos
        List<CriticalityClassifier.Summary> s = new CriticalityClassifier(15.0, 3).summarize(all);
        CriticalityClassifier.Summary t1 = s.stream().filter(x -> x.entityId().equals("T1")).findFirst().orElseThrow();
        CriticalityClassifier.Summary t2 = s.stream().filter(x -> x.entityId().equals("T2")).findFirst().orElseThrow();
        assertEquals(3, t1.monthsAboveThreshold());
        assertEquals(1, t1.maxConsecutiveMonthsAbove());
        assertFalse(t1.critical());
        assertEquals(3, t2.maxConsecutiveMonthsAbove());
        assertTrue(t2.critical());
    }

    @Test
    void missingMonthBreaksConsecutiveRun() {
        List<MonthlyBalance> all = new ArrayList<>();
        all.add(b("T1", 1, 100, 50));
        all.add(b("T1", 3, 100, 50)); // falta febrero
        CriticalityClassifier.Summary s = new CriticalityClassifier(10.0, 2).summarize(all).get(0);
        assertEquals(1, s.maxConsecutiveMonthsAbove());
        assertFalse(s.critical());
    }

    @Test
    void annualPctIsEnergyWeighted() {
        List<MonthlyBalance> all = List.of(b("T1", 1, 100, 90), b("T1", 2, 300, 210)); // 10 + 90 / 400
        CriticalityClassifier.Summary s = new CriticalityClassifier(null, 1).summarize(all).get(0);
        assertEquals(25.0, s.annualLossPct(), 1e-9);
        assertEquals(30.0, s.maxMonthlyLossPct(), 1e-9);
    }
}
