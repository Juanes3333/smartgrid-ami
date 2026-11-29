package co.edu.icesi.smartgrid.monolith.cod;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Topología de la red para el COD, leída de los CSV del dataset del profesor en 205m05 (no se copian al repositorio):
 * {@code circuitos.csv} (circuit_id, nombre, subestacion_id, zona, tension_nominal_kv),
 * {@code transformadores.csv} (transformer_id, circuit_id, macromedidor_id, capacidad_kva, latitud, longitud, barrio) y
 * {@code medidores.csv} (meter_id, transformer_id, tipo_usuario, latitud, longitud, estrato).
 */
public final class TopologyCatalog {

    public record Circuit(String id, String name, String zone) {
    }

    public record Transformer(String id, String circuitId, String macroId, double kva, double lat, double lon,
                              String sector) {
    }

    public record Meter(String id, String transformerId, String userType, double lat, double lon) {
    }

    private final Map<String, Circuit> circuits = new LinkedHashMap<>();
    private final Map<String, Transformer> transformers = new LinkedHashMap<>();
    private final Map<String, Meter> meters = new LinkedHashMap<>();
    private final Map<String, String> macroToTransformer = new HashMap<>();
    private final Map<String, List<String>> metersByTransformer = new HashMap<>();
    private final Map<String, List<String>> transformersByCircuit = new HashMap<>();

    public static TopologyCatalog load(Path dir) throws IOException {
        TopologyCatalog c = new TopologyCatalog();
        for (Map<String, String> r : read(dir.resolve("circuitos.csv"))) {
            c.circuits.put(r.get("circuit_id"), new Circuit(r.get("circuit_id"), r.get("nombre"), r.get("zona")));
        }
        for (Map<String, String> r : read(dir.resolve("transformadores.csv"))) {
            Transformer t = new Transformer(r.get("transformer_id"), r.get("circuit_id"), r.get("macromedidor_id"),
                    num(r.get("capacidad_kva")), num(r.get("latitud")), num(r.get("longitud")), r.get("barrio"));
            c.transformers.put(t.id(), t);
            c.macroToTransformer.put(t.macroId(), t.id());
            c.transformersByCircuit.computeIfAbsent(t.circuitId(), k -> new ArrayList<>()).add(t.id());
        }
        for (Map<String, String> r : read(dir.resolve("medidores.csv"))) {
            Meter m = new Meter(r.get("meter_id"), r.get("transformer_id"), r.get("tipo_usuario"),
                    num(r.get("latitud")), num(r.get("longitud")));
            c.meters.put(m.id(), m);
            c.metersByTransformer.computeIfAbsent(m.transformerId(), k -> new ArrayList<>()).add(m.id());
        }
        if (c.circuits.isEmpty() || c.transformers.isEmpty()) {
            throw new IOException("Topología vacía en " + dir);
        }
        return c;
    }

    public Map<String, Circuit> circuits() {
        return Collections.unmodifiableMap(circuits);
    }

    public Map<String, Transformer> transformers() {
        return Collections.unmodifiableMap(transformers);
    }

    public Map<String, Meter> meters() {
        return Collections.unmodifiableMap(meters);
    }

    public List<String> metersOf(String transformerId) {
        return metersByTransformer.getOrDefault(transformerId, List.of());
    }

    public List<String> transformersOf(String circuitId) {
        return transformersByCircuit.getOrDefault(circuitId, List.of());
    }

    /** Transformador al que pertenece un dispositivo (medidor o macromedidor), según la topología oficial. */
    public String transformerOfDevice(String deviceId) {
        Meter m = meters.get(deviceId);
        if (m != null) return m.transformerId();
        return macroToTransformer.get(deviceId);
    }

    public boolean isMacro(String deviceId) {
        return macroToTransformer.containsKey(deviceId);
    }

    private static double num(String s) {
        try {
            return s == null || s.isBlank() ? Double.NaN : Double.parseDouble(s.trim());
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    private static List<Map<String, String>> read(Path file) throws IOException {
        List<Map<String, String>> rows = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String header = r.readLine();
            if (header == null) return rows;
            List<String> cols = split(header.replace("﻿", ""));
            String line;
            while ((line = r.readLine()) != null) {
                if (line.isBlank()) continue;
                List<String> v = split(line);
                Map<String, String> row = new HashMap<>();
                for (int i = 0; i < cols.size() && i < v.size(); i++) row.put(cols.get(i).trim(), v.get(i).trim());
                rows.add(row);
            }
        }
        return rows;
    }

    /** CSV con comillas dobles opcionales. */
    static List<String> split(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean quoted = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (quoted) {
                if (ch == '"' && i + 1 < line.length() && line.charAt(i + 1) == '"') {
                    cur.append('"');
                    i++;
                } else if (ch == '"') {
                    quoted = false;
                } else {
                    cur.append(ch);
                }
            } else if (ch == '"') {
                quoted = true;
            } else if (ch == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(ch);
            }
        }
        out.add(cur.toString());
        return out;
    }
}
