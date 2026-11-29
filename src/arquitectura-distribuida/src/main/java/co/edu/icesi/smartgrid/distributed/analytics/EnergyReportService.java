package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.balance.CriticalityClassifier;
import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.TreeSet;

/**
 * {@code EnergyReportService} del Deployment ({@code IBalanceQuery}): consulta el balance mensual, el % de pérdidas
 * y el ranking de críticos guardados por {@link MonthlyBalanceRepository} (casos de uso "Retrieve Monthly Balance
 * Results", "Query Energy Balance and Losses" y "View Critical Elements Ranking"). Solo lectura.
 *
 * <p>La autorización de clientes externos va antes, en {@code ExternalQueryProxy} y en el COD; este servicio solo
 * escucha dentro de la red del prototipo.
 */
public final class EnergyReportService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final MonthlyBalanceRepository repository;

    public EnergyReportService(MonthlyBalanceRepository repository) {
        this.repository = repository;
    }

    /** El análisis pedido si existe, o el último guardado si {@code analysisId} es nulo. */
    public Optional<String> resolve(String analysisId) throws Exception {
        if (analysisId == null || analysisId.isBlank()) return repository.latestAnalysisId();
        return repository.exists(analysisId) ? Optional.of(analysisId) : Optional.empty();
    }

    public ObjectNode balances(String analysisId, MonthlyBalance.Level level, YearMonth month) throws Exception {
        ObjectNode n = JSON.createObjectNode();
        n.put("analysisId", analysisId);
        n.put("level", level.name());
        if (month != null) n.put("month", month.toString());
        ArrayNode rows = n.putArray("balances");
        for (MonthlyBalance b : repository.monthly(analysisId, level, month)) {
            ObjectNode r = rows.addObject();
            r.put("entityId", b.entityId());
            r.put("circuitId", b.circuitId());
            r.put("month", b.month().toString());
            r.put("macroKwh", b.macroKwh());
            r.put("metersKwh", b.metersKwh());
            r.put("metersWithData", b.metersWithData());
            r.put("metersExpected", b.metersExpected());
            r.put("lossKwh", b.lossKwh());
            r.put("lossPct", b.lossPct());
            ArrayNode flags = r.putArray("flags");
            new TreeSet<>(b.flags().stream().map(Enum::name).toList()).forEach(flags::add);
        }
        return n;
    }

    /** Ranking anual; con {@code criticalOnly} solo las entidades marcadas como críticas. */
    public ObjectNode ranking(String analysisId, MonthlyBalance.Level level, boolean criticalOnly) throws Exception {
        List<CriticalityClassifier.Summary> list = repository.ranking(analysisId, level);
        ObjectNode n = JSON.createObjectNode();
        n.put("analysisId", analysisId);
        n.put("level", level.name());
        boolean thresholdConfigured = list.stream().anyMatch(s -> s.critical() != null);
        n.put("criticalityThresholdConfigured", thresholdConfigured);
        ArrayNode rows = n.putArray("ranking");
        int rank = 1;
        for (CriticalityClassifier.Summary s : list) {
            int r0 = rank++;
            if (criticalOnly && !Boolean.TRUE.equals(s.critical())) continue;
            ObjectNode r = rows.addObject();
            r.put("rank", r0);
            r.put("entityId", s.entityId());
            r.put("circuitId", s.circuitId());
            r.put("monthsWithPct", s.monthsWithPct());
            r.put("totalMacroKwh", s.totalMacroKwh());
            r.put("totalLossKwh", s.totalLossKwh());
            r.put("annualLossPct", s.annualLossPct());
            r.put("maxMonthlyLossPct", s.maxMonthlyLossPct());
            r.put("monthsAboveThreshold", s.monthsAboveThreshold());
            r.put("maxConsecutiveMonthsAbove", s.maxConsecutiveMonthsAbove());
            if (s.critical() == null) r.putNull("critical");
            else r.put("critical", s.critical());
        }
        return n;
    }

    /** Resultado completo de un análisis: ranking de transformadores y de circuitos. */
    public ObjectNode results(String analysisId) throws Exception {
        ObjectNode n = JSON.createObjectNode();
        n.put("analysisId", analysisId);
        n.set("transformers", ranking(analysisId, MonthlyBalance.Level.TRANSFORMER, false).get("ranking"));
        n.set("circuits", ranking(analysisId, MonthlyBalance.Level.CIRCUIT, false).get("ranking"));
        return n;
    }
}
