package co.edu.icesi.smartgrid.operational;

import java.util.Map;

/** {@code StrategyRegistry}: elige la {@link EventProcessingStrategy} según el código de evento. */
public final class StrategyRegistry {

    public record Classification(String category, String priority) {
    }

    static final String FIELD_REPORT = "FIELD_REPORT";

    private static final Map<String, EventProcessingStrategy> STRATEGIES = Map.of(
            "NORMAL", new EventProcessingStrategy.Normal(),
            "VOLTAGE_SAG", new EventProcessingStrategy.VoltageDrop(),
            "OVERLOAD", new EventProcessingStrategy.Overload(),
            "LAST_GASP", new EventProcessingStrategy.LastGasp(),
            "TAMPER_ALARM", new EventProcessingStrategy.Tamper(),
            FIELD_REPORT, new EventProcessingStrategy.FieldReport());

    static EventProcessingStrategy lookup(String eventCode) {
        EventProcessingStrategy s = STRATEGIES.get(eventCode);
        if (s == null) throw new IllegalArgumentException("Evento sin estrategia: " + eventCode);
        return s;
    }

    /** Compatibilidad: clasificación de un código de evento de telemetría. */
    public static Classification classify(String code) {
        return lookup(code).classify(new String[0]);
    }
}
