package co.edu.icesi.smartgrid.analytics.balance;

import java.time.YearMonth;
import java.util.Set;

/**
 * Balance energético de una entidad (transformador o circuito) en un mes.
 *
 * <p>PérdidaMensual = E_macromedidor - Σ E_smartmeter ; %Pérdidas = PérdidaMensual / E_macromedidor × 100
 * (fórmulas del PDF, sección 2.4 punto 4).
 *
 * @param level          TRANSFORMER o CIRCUIT
 * @param entityId       id del transformador o del circuito
 * @param circuitId      circuito (para transformadores; puede ser null si la topología no lo trae)
 * @param month          periodo
 * @param macroKwh       energía de macromedidor(es); null si no disponible
 * @param metersKwh      suma de energía de medidores inteligentes con datos
 * @param metersWithData medidores (o transformadores, en nivel circuito) que aportaron datos
 * @param metersExpected medidores (o transformadores) esperados según topología
 * @param lossKwh        pérdida absoluta; null si macroKwh es null
 * @param lossPct        % de pérdidas; null si macroKwh es null o &lt;= 0
 * @param flags          advertencias
 */
public record MonthlyBalance(Level level,
                             String entityId,
                             String circuitId,
                             YearMonth month,
                             Double macroKwh,
                             double metersKwh,
                             int metersWithData,
                             int metersExpected,
                             Double lossKwh,
                             Double lossPct,
                             Set<BalanceFlag> flags) {

    public enum Level { TRANSFORMER, CIRCUIT }
}
