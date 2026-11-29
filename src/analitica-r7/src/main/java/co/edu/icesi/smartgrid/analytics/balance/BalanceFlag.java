package co.edu.icesi.smartgrid.analytics.balance;

/** Advertencias asociadas a un resultado de balance. No se ocultan: viajan con el resultado. */
public enum BalanceFlag {
    /** El transformador no tiene macromedidor en la topología o el macromedidor no tiene datos ese mes. No se calcula %. */
    MACRO_MISSING,
    /** Energía del macromedidor = 0 (o negativa). El % no está definido; se deja vacío. */
    MACRO_NON_POSITIVE,
    /** El transformador no tiene medidores inteligentes en la topología. */
    NO_METERS_IN_TOPOLOGY,
    /** Uno o más medidores del transformador no tienen datos ese mes: la suma puede estar subestimada. */
    METERS_MISSING_DATA,
    /** La suma de medidores supera al macromedidor. Significado físico PENDIENTE de validar. */
    NEGATIVE_LOSS,
    /** (Circuito) Hay transformadores del circuito excluidos por no tener % calculable ese mes. */
    INCOMPLETE_TRANSFORMERS
}
