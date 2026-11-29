package co.edu.icesi.smartgrid.analytics.domain;

/** Tipos de anomalía de datos que el procesamiento detecta y reporta (no oculta). */
public enum AnomalyType {
    /** Fila que no se pudo interpretar (columnas faltantes, número o fecha inválidos). */
    UNPARSEABLE_ROW,
    /** Valor de energía nulo, NaN, infinito o negativo. */
    INVALID_ENERGY_VALUE,
    /** Misma marca de tiempo y mismo valor que la lectura anterior del dispositivo. Se ignora. */
    DUPLICATE_READING,
    /** Misma marca de tiempo que la lectura anterior pero con valor distinto. Se conserva la primera. */
    CONFLICTING_DUPLICATE,
    /** Marca de tiempo anterior a la última lectura válida del dispositivo. Se descarta. */
    OUT_OF_ORDER,
    /** Contador acumulado que disminuye (reinicio/rollover). Se trata según {@link CounterDecreasePolicy}. */
    COUNTER_DECREASE,
    /** Intervalo entre lecturas mayor al máximo configurado. Se contabiliza igualmente (contador acumulado). */
    LONG_GAP,
    /** Lectura de un dispositivo que no aparece en la topología. */
    DEVICE_NOT_IN_TOPOLOGY,
    /** Lectura cuyo mes no corresponde a la partición (mes) que procesa el worker. Se descarta. */
    OUTSIDE_PARTITION
}
