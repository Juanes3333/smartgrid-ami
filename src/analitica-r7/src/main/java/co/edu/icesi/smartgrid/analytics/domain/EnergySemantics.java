package co.edu.icesi.smartgrid.analytics.domain;

/**
 * Semántica del campo de energía en el dataset. PENDIENTE de confirmar con el dataset real.
 */
public enum EnergySemantics {
    /** Contador acumulado (cumulative_kwh en R12): el consumo del periodo es la diferencia entre lecturas. */
    CUMULATIVE,
    /** Energía consumida en el intervalo que termina en la marca de tiempo: se suma directamente. */
    INTERVAL
}
