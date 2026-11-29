package co.edu.icesi.smartgrid.analytics.io;

import co.edu.icesi.smartgrid.analytics.balance.CriticalityClassifier;
import co.edu.icesi.smartgrid.analytics.balance.EnergyBalanceCalculator;
import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

/** Escribe resultados en CSV (separador coma, punto decimal, vacío = no calculable). */
public final class ResultCsvWriter {

    public void writeMonthly(Path file, List<MonthlyBalance> balances) throws IOException {
        List<MonthlyBalance> sorted = new ArrayList<>(balances);
        sorted.sort(EnergyBalanceCalculator.BY_LOSS_PCT_DESC);
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write("level,entity_id,circuit_id,month,macro_kwh,meters_kwh,meters_with_data,meters_expected,loss_kwh,loss_pct,flags\n");
            for (MonthlyBalance b : sorted) {
                w.write(String.join(",", b.level().name(), b.entityId(), nz(b.circuitId()), b.month().toString(),
                        num(b.macroKwh()), num(b.metersKwh()), String.valueOf(b.metersWithData()),
                        String.valueOf(b.metersExpected()), num(b.lossKwh()), num(b.lossPct()),
                        String.join("|", new TreeSet<>(b.flags().stream().map(Enum::name).toList()))));
                w.write('\n');
            }
        }
    }

    public void writeSummary(Path file, List<CriticalityClassifier.Summary> summaries) throws IOException {
        try (BufferedWriter w = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            w.write("rank,level,entity_id,circuit_id,months_with_pct,total_macro_kwh,total_loss_kwh,annual_loss_pct,max_monthly_loss_pct,months_above_threshold,max_consecutive_months_above,critical\n");
            int rank = 1;
            for (CriticalityClassifier.Summary s : summaries) {
                w.write(String.join(",", String.valueOf(rank++), s.level().name(), s.entityId(), nz(s.circuitId()),
                        String.valueOf(s.monthsWithPct()), num(s.totalMacroKwh()), num(s.totalLossKwh()),
                        num(s.annualLossPct()), num(s.maxMonthlyLossPct()), String.valueOf(s.monthsAboveThreshold()),
                        String.valueOf(s.maxConsecutiveMonthsAbove()), s.critical() == null ? "" : s.critical().toString()));
                w.write('\n');
            }
        }
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private static String num(Double d) {
        return d == null ? "" : String.format(Locale.ROOT, "%.4f", d);
    }
}
