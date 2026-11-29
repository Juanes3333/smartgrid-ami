package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.balance.CriticalityClassifier;
import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;

import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Solo para pruebas locales: sin durabilidad. No sirve como evidencia de persistencia. */
public final class InMemoryMonthlyBalanceRepository implements MonthlyBalanceRepository {

    private final Map<String, EnergyLossAnalysisService.Result> results = new LinkedHashMap<>();
    private String latest;

    @Override
    public synchronized void save(String analysisId, EnergyLossAnalysisService.Result result) {
        results.remove(analysisId);
        results.put(analysisId, result);
        latest = analysisId;
    }

    @Override
    public synchronized Optional<String> latestAnalysisId() {
        return Optional.ofNullable(latest);
    }

    @Override
    public synchronized boolean exists(String analysisId) {
        return results.containsKey(analysisId);
    }

    @Override
    public synchronized List<MonthlyBalance> monthly(String analysisId, MonthlyBalance.Level level, YearMonth month) {
        EnergyLossAnalysisService.Result r = results.get(analysisId);
        if (r == null) return List.of();
        List<MonthlyBalance> all = level == MonthlyBalance.Level.TRANSFORMER ? r.transformerMonthly() : r.circuitMonthly();
        return all.stream().filter(b -> month == null || b.month().equals(month)).toList();
    }

    @Override
    public synchronized List<CriticalityClassifier.Summary> ranking(String analysisId, MonthlyBalance.Level level) {
        EnergyLossAnalysisService.Result r = results.get(analysisId);
        if (r == null) return List.of();
        return level == MonthlyBalance.Level.TRANSFORMER ? r.transformerSummary() : r.circuitSummary();
    }
}
