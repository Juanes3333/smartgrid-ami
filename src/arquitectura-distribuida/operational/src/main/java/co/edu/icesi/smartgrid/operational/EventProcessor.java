package co.edu.icesi.smartgrid.operational;

/**
 * {@code EventProcessor}: Context del patrón Strategy. Pide a {@link StrategyRegistry} la estrategia del mensaje
 * (por código de evento del datagrama, o la de reporte de campo) y la ejecuta.
 */
final class EventProcessor {

    private EventProcessor() {
    }

    static StrategyRegistry.Classification process(DatagramValidator.Message m) {
        String[] f = m.payload().split(",", -1);
        String key = m.kind().equals("field") ? StrategyRegistry.FIELD_REPORT : f[6];
        return StrategyRegistry.lookup(key).classify(f);
    }

    static StrategyRegistry.Classification classify(String code) {
        return StrategyRegistry.classify(code);
    }
}
