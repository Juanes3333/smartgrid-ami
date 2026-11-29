package co.edu.icesi.smartgrid.monolith.cod;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * {@code CODModel} (MVC) y sujeto del patrón Observer: mantiene el estado operativo de cada dispositivo,
 * transformador y circuito a medida que llegan los datagramas, y avisa a los observadores
 * ({@link GridStateListener}, p. ej. {@link CODMonitoringObserver}) de cada cambio. La regla de estado está en
 * {@link GridState}.
 */
public final class CODModel {

    /** Último estado conocido de un dispositivo (medidor o macromedidor). */
    public record DeviceStatus(String deviceId, String transformerId, LocalDateTime measuredAt, String eventCode,
                               GridState state) {
    }

    /** Cambio que se notifica a los observadores. */
    public record GridChange(String deviceId, String transformerId, String circuitId, String eventCode,
                             GridState deviceState, GridState previousDeviceState, GridState transformerState,
                             GridState circuitState, boolean transformerChanged, boolean circuitChanged,
                             LocalDateTime measuredAt, Instant receivedAt) {

        /** Alarma nueva o vuelta a la normalidad de un dispositivo (lo que va al registro de eventos). */
        public boolean isNotable() {
            return deviceState != GridState.NORMAL || previousDeviceState != GridState.NORMAL;
        }
    }

    /** Observador del estado de la red (patrón Observer). */
    public interface GridStateListener {
        void onGridChange(GridChange change);
    }

    private static final int MAX_EVENTS = 300;

    private final TopologyCatalog catalog;
    private final Map<String, DeviceStatus> devices = new HashMap<>();
    private final Map<String, GridState> transformerStates = new HashMap<>();
    private final Map<String, GridState> circuitStates = new HashMap<>();
    private final Map<String, LocalDateTime> transformerLastSeen = new HashMap<>();
    private final Deque<GridChange> events = new ArrayDeque<>();
    private final List<GridStateListener> listeners = new CopyOnWriteArrayList<>();
    private long datagrams;
    private long unknownDevices;

    public CODModel(TopologyCatalog catalog) {
        this.catalog = catalog;
        catalog.transformers().keySet().forEach(t -> transformerStates.put(t, GridState.NORMAL));
        catalog.circuits().keySet().forEach(c -> circuitStates.put(c, GridState.NORMAL));
    }

    public TopologyCatalog catalog() {
        return catalog;
    }

    public void addListener(GridStateListener l) {
        listeners.add(l);
    }

    public void removeListener(GridStateListener l) {
        listeners.remove(l);
    }

    /**
     * Aplica un datagrama persistido. Las lecturas más viejas que la última conocida del dispositivo no cambian
     * su estado (llegan desordenadas). Devuelve el cambio, o {@code null} si el dispositivo no está en la topología.
     */
    public GridChange apply(String deviceId, String datagramTransformerId, LocalDateTime measuredAt, String eventCode) {
        GridChange change;
        synchronized (this) {
            datagrams++;
            String tr = catalog.transformerOfDevice(deviceId);
            if (tr == null && datagramTransformerId != null && catalog.transformers().containsKey(datagramTransformerId)) {
                tr = datagramTransformerId;
            }
            if (tr == null) {
                unknownDevices++;
                return null;
            }
            DeviceStatus prev = devices.get(deviceId);
            GridState prevState = prev == null ? GridState.NORMAL : prev.state();
            LocalDateTime seen = transformerLastSeen.get(tr);
            if (seen == null || measuredAt.isAfter(seen)) transformerLastSeen.put(tr, measuredAt);
            if (prev != null && prev.measuredAt().isAfter(measuredAt)) {
                return null; // lectura vieja: no cambia el estado actual
            }
            GridState state = GridState.fromEvent(eventCode);
            devices.put(deviceId, new DeviceStatus(deviceId, tr, measuredAt, eventCode, state));
            String circuit = catalog.transformers().get(tr).circuitId();
            GridState oldTr = transformerStates.getOrDefault(tr, GridState.NORMAL);
            GridState newTr = computeTransformer(tr);
            transformerStates.put(tr, newTr);
            GridState oldC = circuitStates.getOrDefault(circuit, GridState.NORMAL);
            GridState newC = computeCircuit(circuit);
            circuitStates.put(circuit, newC);
            change = new GridChange(deviceId, tr, circuit, eventCode, state, prevState, newTr, newC, oldTr != newTr,
                    oldC != newC, measuredAt, Instant.now());
            if (state != prevState) { // alarma nueva, cambio de alarma o normalización
                events.addFirst(change);
                while (events.size() > MAX_EVENTS) events.removeLast();
            }
        }
        for (GridStateListener l : listeners) {
            try {
                l.onGridChange(change);
            } catch (RuntimeException e) {
                System.err.println("[COD] observador falló: " + e);
            }
        }
        return change;
    }

    private GridState computeTransformer(String tr) {
        GridState s = GridState.NORMAL;
        String macro = catalog.transformers().get(tr).macroId();
        DeviceStatus m = devices.get(macro);
        if (m != null) s = GridState.worst(s, m.state());
        for (String meter : catalog.metersOf(tr)) {
            DeviceStatus d = devices.get(meter);
            if (d != null) s = GridState.worst(s, d.state());
        }
        return s;
    }

    private GridState computeCircuit(String circuit) {
        GridState s = GridState.NORMAL;
        for (String tr : catalog.transformersOf(circuit)) s = GridState.worst(s, transformerStates.get(tr));
        return s;
    }

    /** Estado completo, limitado a los circuitos indicados ({@code null} = todos), como JSON. */
    public synchronized String snapshotJson(Set<String> circuitsFilter) {
        List<String> circuitsJson = new ArrayList<>();
        List<String> transformersJson = new ArrayList<>();
        for (TopologyCatalog.Circuit c : catalog.circuits().values()) {
            if (circuitsFilter != null && !circuitsFilter.contains(c.id())) continue;
            Map<GridState, Integer> counts = new EnumMap<>(GridState.class);
            for (String tr : catalog.transformersOf(c.id())) {
                counts.merge(transformerStates.get(tr), 1, Integer::sum);
                transformersJson.add(transformerJson(tr));
            }
            Map<String, String> countJson = new LinkedHashMap<>();
            for (GridState s : GridState.values()) countJson.put(s.name(), String.valueOf(counts.getOrDefault(s, 0)));
            Map<String, String> f = new LinkedHashMap<>();
            f.put("id", Json.str(c.id()));
            f.put("name", Json.str(c.name()));
            f.put("zone", Json.str(c.zone()));
            f.put("state", Json.str(circuitStates.get(c.id()).name()));
            f.put("transformers", String.valueOf(catalog.transformersOf(c.id()).size()));
            f.put("countsByState", Json.obj(countJson));
            circuitsJson.add(Json.obj(f));
        }
        List<String> eventsJson = new ArrayList<>();
        for (GridChange e : events) {
            if (circuitsFilter == null || circuitsFilter.contains(e.circuitId())) eventsJson.add(changeJson(e));
            if (eventsJson.size() >= 100) break;
        }
        Map<String, String> f = new LinkedHashMap<>();
        f.put("circuits", Json.arr(circuitsJson));
        f.put("transformers", Json.arr(transformersJson));
        f.put("events", Json.arr(eventsJson));
        f.put("datagrams", String.valueOf(datagrams));
        f.put("unknownDevices", String.valueOf(unknownDevices));
        f.put("states", statesJson());
        return Json.obj(f);
    }

    /** Detalle de un transformador: sus dispositivos y el estado de cada uno, como JSON. */
    public synchronized String transformerDetailJson(String tr) {
        TopologyCatalog.Transformer t = catalog.transformers().get(tr);
        if (t == null) return null;
        List<String> devs = new ArrayList<>();
        List<String> ids = new ArrayList<>();
        ids.add(t.macroId());
        ids.addAll(catalog.metersOf(tr));
        for (String id : ids) {
            DeviceStatus d = devices.get(id);
            TopologyCatalog.Meter m = catalog.meters().get(id);
            Map<String, String> f = new LinkedHashMap<>();
            f.put("id", Json.str(id));
            f.put("type", Json.str(catalog.isMacro(id) ? "Macromedidor" : (m == null ? "" : m.userType())));
            f.put("state", Json.str(d == null ? GridState.NORMAL.name() : d.state().name()));
            f.put("event", Json.str(d == null ? null : d.eventCode()));
            f.put("measuredAt", Json.str(d == null ? null : d.measuredAt().toString()));
            devs.add(Json.obj(f));
        }
        return "{\"transformer\":" + transformerJson(tr) + ",\"devices\":" + Json.arr(devs) + "}";
    }

    synchronized String transformerJson(String tr) {
        TopologyCatalog.Transformer t = catalog.transformers().get(tr);
        int inAlarm = 0;
        for (String id : catalog.metersOf(tr)) {
            DeviceStatus d = devices.get(id);
            if (d != null && d.state() != GridState.NORMAL) inAlarm++;
        }
        DeviceStatus macro = devices.get(t.macroId());
        if (macro != null && macro.state() != GridState.NORMAL) inAlarm++;
        LocalDateTime seen = transformerLastSeen.get(tr);
        Map<String, String> f = new LinkedHashMap<>();
        f.put("id", Json.str(t.id()));
        f.put("circuitId", Json.str(t.circuitId()));
        f.put("sector", Json.str(t.sector()));
        f.put("kva", Json.num(t.kva()));
        f.put("lat", Json.num(t.lat()));
        f.put("lon", Json.num(t.lon()));
        f.put("state", Json.str(transformerStates.get(tr).name()));
        f.put("devicesInAlarm", String.valueOf(inAlarm));
        f.put("devices", String.valueOf(catalog.metersOf(tr).size() + 1));
        f.put("lastSeen", Json.str(seen == null ? null : seen.toString()));
        return Json.obj(f);
    }

    static String changeJson(GridChange e) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("deviceId", Json.str(e.deviceId()));
        f.put("transformerId", Json.str(e.transformerId()));
        f.put("circuitId", Json.str(e.circuitId()));
        f.put("eventCode", Json.str(e.eventCode()));
        f.put("deviceState", Json.str(e.deviceState().name()));
        f.put("previousDeviceState", Json.str(e.previousDeviceState().name()));
        f.put("transformerState", Json.str(e.transformerState().name()));
        f.put("circuitState", Json.str(e.circuitState().name()));
        f.put("measuredAt", Json.str(e.measuredAt().toString()));
        f.put("receivedAt", Json.str(e.receivedAt().toString()));
        return Json.obj(f);
    }

    static String statesJson() {
        Map<String, String> f = new LinkedHashMap<>();
        for (GridState s : GridState.values()) {
            f.put(s.name(), "{\"label\":" + Json.str(s.label()) + ",\"severity\":" + s.severity() + "}");
        }
        return Json.obj(f);
    }

    public synchronized long datagrams() {
        return datagrams;
    }

    public synchronized GridState transformerState(String tr) {
        return transformerStates.get(tr);
    }

    public synchronized GridState circuitState(String c) {
        return circuitStates.get(c);
    }
}
