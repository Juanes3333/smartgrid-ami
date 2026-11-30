package co.edu.icesi.smartgrid.operational;

/**
 * Strategy (P05 del Deployment): cómo se categoriza y prioriza un evento. Las estrategias concretas son
 * {@code VoltageDrop}, {@code Overload}, {@code LastGasp}, {@code Tamper} y {@code FieldReport}, como en el
 * {@code OperationWorkerNode}; {@link StrategyRegistry} elige la estrategia por código de evento y
 * {@link EventProcessor} (Context) la ejecuta.
 */
interface EventProcessingStrategy {

    /** @param fields los campos del mensaje (datagrama R12 o reporte de campo) */
    StrategyRegistry.Classification classify(String[] fields);

    /** Caída de tensión (VOLTAGE_SAG). */
    final class VoltageDrop implements EventProcessingStrategy {
        public StrategyRegistry.Classification classify(String[] f) {
            return new StrategyRegistry.Classification("VOLTAGE_SAG", "HIGH");
        }
    }

    /** Sobrecarga del transformador (OVERLOAD). */
    final class Overload implements EventProcessingStrategy {
        public StrategyRegistry.Classification classify(String[] f) {
            return new StrategyRegistry.Classification("OVERLOAD", "HIGH");
        }
    }

    /** Corte de energía: el medidor perdió la alimentación (LAST_GASP). */
    final class LastGasp implements EventProcessingStrategy {
        public StrategyRegistry.Classification classify(String[] f) {
            return new StrategyRegistry.Classification("OUTAGE", "CRITICAL");
        }
    }

    /** Sospecha de fraude o manipulación física (TAMPER_ALARM). */
    final class Tamper implements EventProcessingStrategy {
        public StrategyRegistry.Classification classify(String[] f) {
            return new StrategyRegistry.Classification("FRAUD", "HIGH");
        }
    }

    /** Reporte de campo de una cuadrilla: la categoría es el tipo de evento y la prioridad la del reporte. */
    final class FieldReport implements EventProcessingStrategy {
        public StrategyRegistry.Classification classify(String[] f) {
            // id_reporte, fecha_hora, tecnico_id, transformer_id, meter_id, tipo_evento, prioridad, estado_atencion
            return new StrategyRegistry.Classification("FIELD:" + f[5], f[6]);
        }
    }

    /** Lectura normal: no genera alerta. */
    final class Normal implements EventProcessingStrategy {
        public StrategyRegistry.Classification classify(String[] f) {
            return new StrategyRegistry.Classification("NORMAL", "NONE");
        }
    }
}
