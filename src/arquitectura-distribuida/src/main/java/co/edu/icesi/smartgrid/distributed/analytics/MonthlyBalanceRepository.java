package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.balance.CriticalityClassifier;
import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;

import java.time.YearMonth;
import java.util.List;
import java.util.Optional;

/**
 * {@code MonthlyBalanceRepository} del Deployment (nodo {@code AnalyticsCoordinatorNode}, esquema
 * {@code monthly_balance} de {@code HistoricalDataNode}). Guarda el balance mensual y el ranking de cada análisis
 * terminado (caso de uso "Persist Monthly Balance Results") y los devuelve a {@link EnergyReportService}
 * ("Retrieve Monthly Balance Results"). Guardar el mismo {@code analysisId} otra vez reemplaza sus filas.
 */
public interface MonthlyBalanceRepository extends AutoCloseable {

    void save(String analysisId, EnergyLossAnalysisService.Result result) throws Exception;

    /** El último análisis guardado, si hay alguno. */
    Optional<String> latestAnalysisId() throws Exception;

    boolean exists(String analysisId) throws Exception;

    /** Balance mensual en el orden del resultado (mayor % primero); {@code month} nulo = todos los meses. */
    List<MonthlyBalance> monthly(String analysisId, MonthlyBalance.Level level, YearMonth month) throws Exception;

    /** Ranking anual con la criticidad, en orden. */
    List<CriticalityClassifier.Summary> ranking(String analysisId, MonthlyBalance.Level level) throws Exception;

    @Override
    default void close() throws Exception {
    }
}
