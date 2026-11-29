package co.edu.icesi.smartgrid.analytics.domain;

/**
 * Qué hacer cuando un contador acumulado disminuye entre dos lecturas consecutivas
 * (reinicio, rollover o dato corrupto). PENDIENTE: la regla definitiva depende del dataset.
 */
public enum CounterDecreasePolicy {
    /** Descarta el intervalo, registra la anomalía y toma la nueva lectura como nueva base. (Por defecto.) */
    SKIP_INTERVAL,
    /** Asume que el contador se reinició en 0: el consumo del intervalo es el valor nuevo. */
    ASSUME_RESET_FROM_ZERO
}
