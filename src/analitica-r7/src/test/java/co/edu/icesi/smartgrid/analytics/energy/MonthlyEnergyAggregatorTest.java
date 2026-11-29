package co.edu.icesi.smartgrid.analytics.energy;

import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import co.edu.icesi.smartgrid.analytics.domain.CounterDecreasePolicy;
import co.edu.icesi.smartgrid.analytics.domain.DataQualityReport;
import co.edu.icesi.smartgrid.analytics.domain.EnergySemantics;
import co.edu.icesi.smartgrid.analytics.domain.MeterReading;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Datos sintéticos: NO son resultados del dataset oficial. */
class MonthlyEnergyAggregatorTest {

    private static final YearMonth JAN = YearMonth.of(2025, 1);
    private static final YearMonth FEB = YearMonth.of(2025, 2);
    private static final double EPS = 1e-9;

    private final DataQualityReport q = new DataQualityReport();

    private MonthlyEnergyAggregator cumulative(CounterDecreasePolicy policy) {
        return new MonthlyEnergyAggregator(EnergySemantics.CUMULATIVE, policy, ZoneOffset.UTC, null, q);
    }

    private static MeterReading r(String id, String ts, double kwh) {
        return new MeterReading(id, Instant.parse(ts), kwh);
    }

    @Test
    void cumulativeUsesDifferencesNotSums() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        a.accept(r("m1", "2025-01-10T00:00:00Z", 100));
        a.accept(r("m1", "2025-01-10T01:00:00Z", 101.5));
        a.accept(r("m1", "2025-01-10T02:00:00Z", 103));
        assertEquals(3.0, a.result().get("m1", JAN).getAsDouble(), EPS);
    }

    @Test
    void firstReadingOnlySetsBaseline() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        a.accept(r("m1", "2025-01-10T00:00:00Z", 500));
        assertTrue(a.result().get("m1", JAN).isEmpty());
        assertEquals(1, a.result().readingCount("m1"));
    }

    @Test
    void duplicateReadingIsIgnored() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        a.accept(r("m1", "2025-01-10T00:00:00Z", 10));
        a.accept(r("m1", "2025-01-10T01:00:00Z", 12));
        a.accept(r("m1", "2025-01-10T01:00:00Z", 12));
        a.accept(r("m1", "2025-01-10T02:00:00Z", 15));
        assertEquals(5.0, a.result().get("m1", JAN).getAsDouble(), EPS);
        assertEquals(1, q.count(AnomalyType.DUPLICATE_READING));
    }

    @Test
    void conflictingDuplicateKeepsFirst() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        a.accept(r("m1", "2025-01-10T00:00:00Z", 10));
        a.accept(r("m1", "2025-01-10T00:00:00Z", 99));
        a.accept(r("m1", "2025-01-10T01:00:00Z", 11));
        assertEquals(1.0, a.result().get("m1", JAN).getAsDouble(), EPS);
        assertEquals(1, q.count(AnomalyType.CONFLICTING_DUPLICATE));
    }

    @Test
    void outOfOrderReadingIsDiscardedAndReported() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        a.accept(r("m1", "2025-01-10T02:00:00Z", 20));
        a.accept(r("m1", "2025-01-10T01:00:00Z", 15));
        a.accept(r("m1", "2025-01-10T03:00:00Z", 22));
        assertEquals(2.0, a.result().get("m1", JAN).getAsDouble(), EPS);
        assertEquals(1, q.count(AnomalyType.OUT_OF_ORDER));
    }

    @Test
    void counterResetSkippedByDefault() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        a.accept(r("m1", "2025-01-10T00:00:00Z", 1000));
        a.accept(r("m1", "2025-01-10T01:00:00Z", 1002));
        a.accept(r("m1", "2025-01-10T02:00:00Z", 1));   // reinicio
        a.accept(r("m1", "2025-01-10T03:00:00Z", 4));
        assertEquals(2.0 + 3.0, a.result().get("m1", JAN).getAsDouble(), EPS);
        assertEquals(1, q.count(AnomalyType.COUNTER_DECREASE));
    }

    @Test
    void counterResetFromZeroPolicyCountsNewValue() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.ASSUME_RESET_FROM_ZERO);
        a.accept(r("m1", "2025-01-10T00:00:00Z", 1000));
        a.accept(r("m1", "2025-01-10T01:00:00Z", 1));
        a.accept(r("m1", "2025-01-10T02:00:00Z", 4));
        assertEquals(1.0 + 3.0, a.result().get("m1", JAN).getAsDouble(), EPS);
    }

    @Test
    void intervalCrossingMonthIsProratedByTime() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        // 6 h en enero (18:00-24:00) y 2 h en febrero: 8 kWh -> 6 / 2
        a.accept(r("m1", "2025-01-31T18:00:00Z", 0));
        a.accept(r("m1", "2025-02-01T02:00:00Z", 8));
        MonthlyEnergyTable t = a.result();
        assertEquals(6.0, t.get("m1", JAN).getAsDouble(), EPS);
        assertEquals(2.0, t.get("m1", FEB).getAsDouble(), EPS);
    }

    @Test
    void readingExactlyAtMonthBoundaryBelongsToPreviousInterval() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        a.accept(r("m1", "2025-01-31T23:00:00Z", 0));
        a.accept(r("m1", "2025-02-01T00:00:00Z", 5));
        a.accept(r("m1", "2025-02-01T01:00:00Z", 7));
        assertEquals(5.0, a.result().get("m1", JAN).getAsDouble(), EPS);
        assertEquals(2.0, a.result().get("m1", FEB).getAsDouble(), EPS);
    }

    @Test
    void gapCoveringWholeMonthStillConservesEnergy() {
        MonthlyEnergyAggregator a = new MonthlyEnergyAggregator(EnergySemantics.CUMULATIVE,
                CounterDecreasePolicy.SKIP_INTERVAL, ZoneOffset.UTC, Duration.ofHours(24), q);
        a.accept(r("m1", "2025-01-01T00:00:00Z", 0));
        a.accept(r("m1", "2025-03-01T00:00:00Z", 59)); // 31 + 28 días
        MonthlyEnergyTable t = a.result();
        assertEquals(31.0, t.get("m1", JAN).getAsDouble(), EPS);
        assertEquals(28.0, t.get("m1", FEB).getAsDouble(), EPS);
        assertFalse(t.get("m1", YearMonth.of(2025, 3)).isPresent());
        assertEquals(1, q.count(AnomalyType.LONG_GAP));
    }

    @Test
    void invalidValuesAreRejected() {
        MonthlyEnergyAggregator a = cumulative(CounterDecreasePolicy.SKIP_INTERVAL);
        a.accept(r("m1", "2025-01-10T00:00:00Z", 10));
        a.accept(r("m1", "2025-01-10T01:00:00Z", Double.NaN));
        a.accept(r("m1", "2025-01-10T02:00:00Z", -3));
        a.accept(r("m1", "2025-01-10T03:00:00Z", 11));
        assertEquals(1.0, a.result().get("m1", JAN).getAsDouble(), EPS);
        assertEquals(2, q.count(AnomalyType.INVALID_ENERGY_VALUE));
    }

    @Test
    void timeZoneDecidesMonth() {
        // 2025-02-01T03:00Z = 2025-01-31 22:00 en Bogotá (UTC-5)
        MonthlyEnergyAggregator a = new MonthlyEnergyAggregator(EnergySemantics.INTERVAL,
                CounterDecreasePolicy.SKIP_INTERVAL, java.time.ZoneId.of("America/Bogota"), null, q);
        a.accept(r("m1", "2025-02-01T03:00:00Z", 4));
        assertEquals(4.0, a.result().get("m1", JAN).getAsDouble(), EPS);
    }

    @Test
    void intervalSemanticsSumsValues() {
        MonthlyEnergyAggregator a = new MonthlyEnergyAggregator(EnergySemantics.INTERVAL,
                CounterDecreasePolicy.SKIP_INTERVAL, ZoneOffset.UTC, null, q);
        a.accept(r("m1", "2025-01-31T23:45:00Z", 0.5));
        a.accept(r("m1", "2025-02-01T00:15:00Z", 0.25));
        a.accept(r("m1", "2025-02-01T00:15:00Z", 0.25)); // duplicado
        assertEquals(0.5, a.result().get("m1", JAN).getAsDouble(), EPS);
        assertEquals(0.25, a.result().get("m1", FEB).getAsDouble(), EPS);
    }
}
