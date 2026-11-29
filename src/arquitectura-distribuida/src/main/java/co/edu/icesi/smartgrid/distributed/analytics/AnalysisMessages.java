package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionTask;
import co.edu.icesi.smartgrid.analytics.distributed.MonthPartitionWorker;
import co.edu.icesi.smartgrid.analytics.domain.AnomalyType;
import co.edu.icesi.smartgrid.analytics.domain.DataQualityReport;
import co.edu.icesi.smartgrid.analytics.energy.PartialEnergy;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * JSON de las colas {@code AnalyticsTaskQueue} y {@code AnalyticsResultQueue} (contrato propuesto por Persona 3
 * el 2026-11-29, con {@code quality = {counts, samples}} porque el agregador también une los ejemplos).
 * Los kWh van como número JSON con la precisión completa de {@code double} (Jackson escribe el texto más
 * corto que vuelve al mismo double), así el resultado distribuido es idéntico al secuencial.
 * Las marcas de tiempo van en ISO-8601 UTC ({@link Instant#toString()}).
 */
public final class AnalysisMessages {

    private static final ObjectMapper JSON = new ObjectMapper();

    private AnalysisMessages() {
    }

    // ---------------------------------------------------------------- tarea

    public static byte[] encodeTask(String analysisId, MonthPartitionTask t) throws IOException {
        return JSON.writeValueAsBytes(new AnalysisTask(analysisId, t.taskId(), t.month().toString(),
                t.file().toString(), t.startByte(), t.endByte()));
    }

    public static AnalysisTask decodeTask(byte[] body) throws IOException {
        AnalysisTask t = JSON.readValue(body, AnalysisTask.class);
        if (t.analysisId() == null || t.taskId() == null || t.month() == null || t.file() == null
                || t.startByte() < 0 || t.endByte() < t.startByte()) {
            throw new IOException("Tarea inválida: " + new String(body, java.nio.charset.StandardCharsets.UTF_8));
        }
        return t;
    }

    public static MonthPartitionTask toPartitionTask(AnalysisTask t) {
        return new MonthPartitionTask(t.taskId(), YearMonth.parse(t.month()), Path.of(t.file()), t.startByte(),
                t.endByte());
    }

    // ---------------------------------------------------------------- resultado

    /** Resultado de una tarea con el {@code analysisId} al que pertenece. */
    public record TaskResult(String analysisId, MonthPartitionWorker.Output output) {
    }

    public static byte[] encodeResult(String analysisId, MonthPartitionWorker.Output o) throws IOException {
        ObjectNode n = JSON.createObjectNode();
        n.put("analysisId", analysisId);
        n.put("taskId", o.taskId());
        n.put("month", o.month().toString());
        n.put("rowsRead", o.rowsRead());
        n.put("bytesRead", o.bytesRead());
        n.put("elapsedMs", o.elapsedNanos() / 1_000_000);
        n.put("acceptedReadings", o.partial().acceptedReadings());
        ObjectNode devices = n.putObject("devices");
        for (Map.Entry<String, PartialEnergy.DeviceSegment> e : new TreeMap<>(o.partial().devices()).entrySet()) {
            PartialEnergy.DeviceSegment s = e.getValue();
            ObjectNode d = devices.putObject(e.getKey());
            d.put("firstTs", s.firstTs() == null ? null : s.firstTs().toString());
            d.put("firstValue", s.firstValue());
            d.put("lastTs", s.lastTs() == null ? null : s.lastTs().toString());
            d.put("lastValue", s.lastValue());
            d.put("readings", s.readings());
            ObjectNode monthly = d.putObject("monthly");
            s.monthly().forEach((m, kwh) -> monthly.put(m.toString(), kwh));
        }
        ObjectNode quality = n.putObject("quality");
        ObjectNode counts = quality.putObject("counts");
        ObjectNode samples = quality.putObject("samples");
        for (AnomalyType t : AnomalyType.values()) {
            long c = o.quality().count(t);
            if (c > 0) counts.put(t.name(), c);
            List<String> ex = o.quality().samples(t);
            if (!ex.isEmpty()) {
                var arr = samples.putArray(t.name());
                ex.forEach(arr::add);
            }
        }
        return JSON.writeValueAsBytes(n);
    }

    public static TaskResult decodeResult(byte[] body) throws IOException {
        JsonNode n = JSON.readTree(body);
        String analysisId = text(n, "analysisId");
        String taskId = text(n, "taskId");
        YearMonth month = YearMonth.parse(text(n, "month"));
        Map<String, PartialEnergy.DeviceSegment> devices = new LinkedHashMap<>();
        var it = required(n, "devices").fields();
        while (it.hasNext()) {
            var e = it.next();
            JsonNode d = e.getValue();
            TreeMap<YearMonth, Double> monthly = new TreeMap<>();
            var mi = required(d, "monthly").fields();
            while (mi.hasNext()) {
                var m = mi.next();
                monthly.put(YearMonth.parse(m.getKey()), m.getValue().doubleValue());
            }
            devices.put(e.getKey(), new PartialEnergy.DeviceSegment(instant(d, "firstTs"),
                    required(d, "firstValue").doubleValue(), instant(d, "lastTs"),
                    required(d, "lastValue").doubleValue(), required(d, "readings").longValue(), monthly));
        }
        DataQualityReport quality = new DataQualityReport();
        JsonNode q = required(n, "quality");
        JsonNode counts = required(q, "counts");
        JsonNode samples = q.path("samples");
        for (AnomalyType t : AnomalyType.values()) {
            long c = counts.path(t.name()).asLong(0);
            List<String> ex = new ArrayList<>();
            samples.path(t.name()).forEach(s -> ex.add(s.asText()));
            quality.restore(t, c, ex);
        }
        PartialEnergy partial = new PartialEnergy(devices, required(n, "acceptedReadings").longValue());
        MonthPartitionWorker.Output out = new MonthPartitionWorker.Output(taskId, month, partial, quality,
                required(n, "rowsRead").longValue(), required(n, "bytesRead").longValue(),
                required(n, "elapsedMs").longValue() * 1_000_000);
        return new TaskResult(analysisId, out);
    }

    private static JsonNode required(JsonNode n, String field) throws IOException {
        JsonNode v = n.get(field);
        if (v == null || v.isNull()) throw new IOException("Falta el campo " + field);
        return v;
    }

    private static String text(JsonNode n, String field) throws IOException {
        return required(n, field).asText();
    }

    private static Instant instant(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : Instant.parse(v.asText());
    }
}
