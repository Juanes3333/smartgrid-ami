package co.edu.icesi.smartgrid.analytics.balance;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Topología de la red: circuito ← transformador ← (macromedidor, medidores inteligentes).
 *
 * <p>PROVISIONAL: el PDF indica que el dataset incluye "la topología CSV de circuitos, transformadores con
 * sus macromedidores y medidores inteligentes asociados", pero aún no se conocen sus columnas. Esta clase
 * solo modela las relaciones; la carga desde CSV está en io.TopologyCsvLoader.
 *
 * <p>Si un mismo hijo aparece asociado a dos padres distintos, se conserva la primera relación y el
 * conflicto se registra en {@link #conflicts()}.
 */
public final class GridTopology {

    private final Map<String, String> transformerToCircuit = new HashMap<>();
    private final Map<String, String> macroToTransformer = new HashMap<>();
    private final Map<String, String> meterToTransformer = new HashMap<>();
    private final Map<String, List<String>> macrosByTransformer = new LinkedHashMap<>();
    private final Map<String, List<String>> metersByTransformer = new LinkedHashMap<>();
    private final Set<String> transformers = new TreeSet<>();
    private final List<String> conflicts = new ArrayList<>();

    public void addTransformerToCircuit(String transformerId, String circuitId) {
        transformers.add(transformerId);
        link(transformerToCircuit, transformerId, circuitId, "transformador->circuito");
    }

    public void addMacroMeter(String macroId, String transformerId) {
        transformers.add(transformerId);
        if (link(macroToTransformer, macroId, transformerId, "macromedidor->transformador")) {
            macrosByTransformer.computeIfAbsent(transformerId, k -> new ArrayList<>()).add(macroId);
        }
    }

    public void addSmartMeter(String meterId, String transformerId) {
        transformers.add(transformerId);
        if (link(meterToTransformer, meterId, transformerId, "medidor->transformador")) {
            metersByTransformer.computeIfAbsent(transformerId, k -> new ArrayList<>()).add(meterId);
        }
    }

    private boolean link(Map<String, String> map, String child, String parent, String kind) {
        String existing = map.putIfAbsent(child, parent);
        if (existing == null) return true;
        if (!existing.equals(parent)) {
            conflicts.add(kind + ": " + child + " asociado a " + existing + " y a " + parent + " (se conserva " + existing + ")");
        }
        return false;
    }

    public Set<String> transformers() {
        return Collections.unmodifiableSet(transformers);
    }

    public Optional<String> circuitOf(String transformerId) {
        return Optional.ofNullable(transformerToCircuit.get(transformerId));
    }

    public List<String> macrosOf(String transformerId) {
        return Collections.unmodifiableList(macrosByTransformer.getOrDefault(transformerId, List.of()));
    }

    public List<String> metersOf(String transformerId) {
        return Collections.unmodifiableList(metersByTransformer.getOrDefault(transformerId, List.of()));
    }

    /** true si el dispositivo es macromedidor o medidor inteligente conocido. */
    public boolean knowsDevice(String deviceId) {
        return macroToTransformer.containsKey(deviceId) || meterToTransformer.containsKey(deviceId);
    }

    public boolean isMacro(String deviceId) {
        return macroToTransformer.containsKey(deviceId);
    }

    public int macroCount() {
        return macroToTransformer.size();
    }

    public int smartMeterCount() {
        return meterToTransformer.size();
    }

    public Set<String> circuits() {
        return new TreeSet<>(transformerToCircuit.values());
    }

    public List<String> conflicts() {
        return Collections.unmodifiableList(conflicts);
    }
}
