package co.edu.icesi.smartgrid.analytics.balance;

import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance.Level;
import co.edu.icesi.smartgrid.analytics.energy.MonthlyEnergyTable;

import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Calcula el balance energético mensual y el % de pérdidas no técnicas por transformador y por circuito.
 *
 * <p>Nivel circuito: suma macromedidores y medidores de los transformadores del circuito cuyo % es
 * calculable ese mes (macro disponible y &gt; 0). Los excluidos se señalan con
 * {@link BalanceFlag#INCOMPLETE_TRANSFORMERS}. PENDIENTE de validar: si el circuito tiene un medidor de
 * cabecera propio, el balance de circuito debería usarlo (el PDF no lo menciona).
 */
public final class EnergyBalanceCalculator {

    public List<MonthlyBalance> transformerBalances(GridTopology topology,
                                                    MonthlyEnergyTable energy,
                                                    Collection<YearMonth> months) {
        List<MonthlyBalance> out = new ArrayList<>();
        for (String t : topology.transformers()) {
            String circuit = topology.circuitOf(t).orElse(null);
            List<String> macros = topology.macrosOf(t);
            List<String> meters = topology.metersOf(t);
            for (YearMonth ym : months) {
                EnumSet<BalanceFlag> flags = EnumSet.noneOf(BalanceFlag.class);

                Double macro = null;
                for (String m : macros) {
                    OptionalDouble e = energy.get(m, ym);
                    if (e.isPresent()) macro = (macro == null ? 0 : macro) + e.getAsDouble();
                }

                double metersSum = 0;
                int withData = 0;
                for (String m : meters) {
                    OptionalDouble e = energy.get(m, ym);
                    if (e.isPresent()) {
                        metersSum += e.getAsDouble();
                        withData++;
                    }
                }
                if (meters.isEmpty()) flags.add(BalanceFlag.NO_METERS_IN_TOPOLOGY);
                else if (withData < meters.size()) flags.add(BalanceFlag.METERS_MISSING_DATA);

                out.add(build(Level.TRANSFORMER, t, circuit, ym, macro, metersSum, withData, meters.size(), flags));
            }
        }
        return out;
    }

    public List<MonthlyBalance> circuitBalances(GridTopology topology, List<MonthlyBalance> transformerBalances) {
        // circuito -> mes -> balances de sus transformadores
        Map<String, Map<YearMonth, List<MonthlyBalance>>> grouped = new TreeMap<>();
        for (MonthlyBalance b : transformerBalances) {
            if (b.circuitId() == null) continue; // transformadores sin circuito: se reportan aparte
            grouped.computeIfAbsent(b.circuitId(), k -> new TreeMap<>())
                    .computeIfAbsent(b.month(), k -> new ArrayList<>()).add(b);
        }
        List<MonthlyBalance> out = new ArrayList<>();
        grouped.forEach((circuit, byMonth) -> byMonth.forEach((ym, list) -> {
            EnumSet<BalanceFlag> flags = EnumSet.noneOf(BalanceFlag.class);
            double macro = 0, meters = 0;
            int included = 0;
            for (MonthlyBalance b : list) {
                if (b.lossPct() == null) continue;
                macro += b.macroKwh();
                meters += b.metersKwh();
                included++;
                if (b.flags().contains(BalanceFlag.METERS_MISSING_DATA)) flags.add(BalanceFlag.METERS_MISSING_DATA);
            }
            if (included < list.size()) flags.add(BalanceFlag.INCOMPLETE_TRANSFORMERS);
            Double macroOrNull = included == 0 ? null : macro;
            out.add(build(Level.CIRCUIT, circuit, circuit, ym, macroOrNull, meters, included, list.size(), flags));
        }));
        return out;
    }

    /** Transformadores de la topología sin circuito asociado. */
    public Set<String> transformersWithoutCircuit(GridTopology topology) {
        Set<String> s = new TreeSet<>();
        for (String t : topology.transformers()) if (topology.circuitOf(t).isEmpty()) s.add(t);
        return s;
    }

    /** Dispositivos con lecturas que no aparecen en la topología (p. ej. medidor sin transformador). */
    public Set<String> devicesNotInTopology(GridTopology topology, MonthlyEnergyTable energy) {
        Set<String> s = new TreeSet<>();
        for (String d : energy.devices()) if (!topology.knowsDevice(d)) s.add(d);
        return s;
    }

    private static MonthlyBalance build(Level level, String id, String circuit, YearMonth ym, Double macro,
                                        double metersSum, int withData, int expected, EnumSet<BalanceFlag> flags) {
        Double loss = null, pct = null;
        if (macro == null) {
            flags.add(BalanceFlag.MACRO_MISSING);
        } else {
            loss = macro - metersSum;
            if (macro > 0) pct = loss / macro * 100.0;
            else flags.add(BalanceFlag.MACRO_NON_POSITIVE);
            if (loss < 0) flags.add(BalanceFlag.NEGATIVE_LOSS);
        }
        return new MonthlyBalance(level, id, circuit, ym, macro, metersSum, withData, expected, loss, pct,
                Set.copyOf(flags));
    }

    /** Orden para inspección: mayor % de pérdidas primero; los no calculables al final. */
    public static final Comparator<MonthlyBalance> BY_LOSS_PCT_DESC =
            Comparator.comparing(MonthlyBalance::lossPct, Comparator.nullsLast(Comparator.reverseOrder()))
                    .thenComparing(MonthlyBalance::entityId)
                    .thenComparing(MonthlyBalance::month);
}
