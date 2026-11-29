package co.edu.icesi.smartgrid.analytics.balance;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Resume el año por entidad y, si hay umbral configurado, marca entidades críticas.
 *
 * <p>IMPORTANTE: el PDF exige "clasificar e identificar automáticamente los transformadores y circuitos
 * críticos con fugas o hurtos continuos", pero NO fija el umbral. Por eso:
 * <ul>
 *   <li>sin umbral ({@code thresholdPct == null}) solo se calcula y ordena; {@code critical} queda null;</li>
 *   <li>con umbral, una entidad es crítica si su % mensual es &gt;= umbral durante al menos
 *       {@code minConsecutiveMonths} meses calendario consecutivos ("continuos"). Ambos valores son
 *       decisión PENDIENTE del equipo/profesor.</li>
 * </ul>
 */
public final class CriticalityClassifier {

    private final Double thresholdPct;
    private final int minConsecutiveMonths;

    public CriticalityClassifier(Double thresholdPct, int minConsecutiveMonths) {
        if (minConsecutiveMonths < 1) throw new IllegalArgumentException("minConsecutiveMonths >= 1");
        this.thresholdPct = thresholdPct;
        this.minConsecutiveMonths = minConsecutiveMonths;
    }

    public record Summary(MonthlyBalance.Level level,
                          String entityId,
                          String circuitId,
                          int monthsWithPct,
                          double totalMacroKwh,
                          double totalLossKwh,
                          Double annualLossPct,
                          Double maxMonthlyLossPct,
                          int monthsAboveThreshold,
                          int maxConsecutiveMonthsAbove,
                          Boolean critical) {
    }

    /** Resúmenes ordenados de mayor a menor % anual (energía perdida / energía de macromedidor del año). */
    public List<Summary> summarize(List<MonthlyBalance> balances) {
        Map<String, TreeMap<YearMonth, MonthlyBalance>> byEntity = new LinkedHashMap<>();
        for (MonthlyBalance b : balances) {
            byEntity.computeIfAbsent(b.level() + "|" + b.entityId(), k -> new TreeMap<>()).put(b.month(), b);
        }
        List<Summary> out = new ArrayList<>();
        for (TreeMap<YearMonth, MonthlyBalance> months : byEntity.values()) {
            MonthlyBalance any = months.firstEntry().getValue();
            int withPct = 0, above = 0, run = 0, maxRun = 0;
            double macro = 0, loss = 0;
            Double maxPct = null;
            YearMonth prevAbove = null;
            for (MonthlyBalance b : months.values()) {
                if (b.lossPct() == null) {
                    run = 0;
                    prevAbove = null;
                    continue;
                }
                withPct++;
                macro += b.macroKwh();
                loss += b.lossKwh();
                maxPct = maxPct == null ? b.lossPct() : Math.max(maxPct, b.lossPct());
                if (thresholdPct != null && b.lossPct() >= thresholdPct) {
                    above++;
                    run = (prevAbove != null && prevAbove.plusMonths(1).equals(b.month())) ? run + 1 : 1;
                    prevAbove = b.month();
                    maxRun = Math.max(maxRun, run);
                } else {
                    run = 0;
                    prevAbove = null;
                }
            }
            Double annualPct = macro > 0 ? loss / macro * 100.0 : null;
            Boolean critical = thresholdPct == null ? null : maxRun >= minConsecutiveMonths;
            out.add(new Summary(any.level(), any.entityId(), any.circuitId(), withPct, macro, loss, annualPct,
                    maxPct, above, maxRun, critical));
        }
        out.sort(Comparator.comparing(Summary::annualLossPct, Comparator.nullsLast(Comparator.reverseOrder()))
                .thenComparing(Summary::entityId));
        return out;
    }
}
