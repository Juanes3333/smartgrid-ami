package co.edu.icesi.smartgrid.monolith.cod;

/**
 * Estado operativo de un medidor, transformador o circuito (R4: normal, advertencia de sobrecarga, corte de
 * energía o sospecha de fraude). Regla acordada por el equipo el 2026-11-29 (propuesta técnica): el último
 * evento de cada medidor fija su estado; el transformador toma el peor estado de su macromedidor y sus medidores,
 * y el circuito el peor de sus transformadores. Orden de gravedad: corte > fraude > sobrecarga > advertencia > normal.
 */
public enum GridState {
    NORMAL(0, "Normal"),
    ADVERTENCIA(1, "Advertencia (caída de tensión)"),
    SOBRECARGA(2, "Advertencia de sobrecarga"),
    FRAUDE(3, "Sospecha de fraude"),
    CORTE(4, "Corte de energía");

    private final int severity;
    private final String label;

    GridState(int severity, String label) {
        this.severity = severity;
        this.label = label;
    }

    public int severity() {
        return severity;
    }

    public String label() {
        return label;
    }

    /** Estado que fija un código de evento del datagrama (R12); códigos desconocidos se tratan como NORMAL. */
    public static GridState fromEvent(String eventCode) {
        if (eventCode == null) return NORMAL;
        return switch (eventCode) {
            case "LAST_GASP" -> CORTE;
            case "TAMPER_ALARM" -> FRAUDE;
            case "OVERLOAD" -> SOBRECARGA;
            case "VOLTAGE_SAG" -> ADVERTENCIA;
            default -> NORMAL;
        };
    }

    public static GridState worst(GridState a, GridState b) {
        return a.severity >= b.severity ? a : b;
    }
}
