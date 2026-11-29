package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.YearMonth;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.Executors;

/**
 * HTTP/REST (JSON) del {@code AnalyticsCoordinatorNode}: {@code IAnalisysJob} y {@code IBalanceQuery}.
 * <pre>
 * POST /api/analyses {"year":2025}            → 202 {analysisId, status}; 400 año inválido; 409 ya hay uno en curso
 * GET  /api/analyses/{id}                     → 200 {analysisId, status, completedTasks, totalTasks, error}; 404
 * GET  /api/analyses/{id}/results             → 200 ranking de transformadores y circuitos; 409 aún no listo; 404
 * GET  /api/balances?level=TRANSFORMER|CIRCUIT[&amp;month=2025-03][&amp;analysisId=...] → balance mensual (último análisis por defecto)
 * GET  /api/ranking?level=...[&amp;criticalOnly=true][&amp;analysisId=...]               → ranking anual y críticos
 * GET  /health
 * </pre>
 * Rutas y códigos según la propuesta de Persona 3 (contrato del 2026-11-29).
 */
public final class AnalyticsHttpApi {

    private static final ObjectMapper JSON = new ObjectMapper();

    private AnalyticsHttpApi() {
    }

    public static HttpServer start(String bind, int port, AnalysisJobService jobs, EnergyReportService reports)
            throws IOException {
        HttpServer server = HttpServer.create(new InetSocketAddress(bind, port), 0);
        server.setExecutor(Executors.newFixedThreadPool(4));
        server.createContext("/health", x -> handle(x, () -> reply(x, 200, JSON.createObjectNode().put("status", "UP"))));
        server.createContext("/api/analyses", x -> handle(x, () -> analyses(x, jobs, reports)));
        server.createContext("/api/balances", x -> handle(x, () -> {
            if (!get(x)) return;
            Map<String, String> q = query(x);
            MonthlyBalance.Level level = level(q);
            YearMonth month = q.containsKey("month") ? YearMonth.parse(q.get("month")) : null;
            Optional<String> id = reports.resolve(q.get("analysisId"));
            if (id.isEmpty()) error(x, 404, "No hay análisis guardados con ese id");
            else reply(x, 200, reports.balances(id.get(), level, month));
        }));
        server.createContext("/api/ranking", x -> handle(x, () -> {
            if (!get(x)) return;
            Map<String, String> q = query(x);
            Optional<String> id = reports.resolve(q.get("analysisId"));
            if (id.isEmpty()) error(x, 404, "No hay análisis guardados con ese id");
            else reply(x, 200, reports.ranking(id.get(), level(q), Boolean.parseBoolean(q.get("criticalOnly"))));
        }));
        server.start();
        return server;
    }

    private static void analyses(HttpExchange x, AnalysisJobService jobs, EnergyReportService reports) throws Exception {
        String[] parts = x.getRequestURI().getPath().replaceAll("/+$", "").split("/");
        // ["", "api", "analyses", id?, "results"?]
        if (parts.length == 3) {
            if (!x.getRequestMethod().equals("POST")) {
                error(x, 405, "POST requerido");
                return;
            }
            JsonNode body = JSON.readTree(x.getRequestBody().readNBytes(4096));
            if (body == null || !body.path("year").canConvertToInt()) {
                error(x, 400, "Se requiere {\"year\": <año>}");
                return;
            }
            try {
                AnalysisStatus s = jobs.start(body.get("year").intValue());
                reply(x, 202, JSON.createObjectNode().put("analysisId", s.analysisId()).put("status", s.status().name()));
            } catch (AnalysisJobService.BusyException e) {
                error(x, 409, e.getMessage());
            } catch (IllegalArgumentException e) {
                error(x, 400, e.getMessage());
            }
            return;
        }
        if (!get(x)) return;
        Optional<AnalysisStatus> st = jobs.status(parts[3]);
        if (st.isEmpty()) {
            error(x, 404, "Análisis desconocido");
            return;
        }
        AnalysisStatus s = st.get();
        if (parts.length == 4) {
            ObjectNode n = JSON.createObjectNode().put("analysisId", s.analysisId()).put("status", s.status().name())
                    .put("completedTasks", s.completedTasks()).put("totalTasks", s.totalTasks());
            if (s.error() != null) n.put("error", s.error());
            reply(x, 200, n);
        } else if (parts.length == 5 && parts[4].equals("results")) {
            if (s.status() != AnalysisStatus.State.COMPLETED) error(x, 409, "El análisis está " + s.status());
            else reply(x, 200, reports.results(s.analysisId()));
        } else {
            error(x, 404, "Ruta desconocida");
        }
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void handle(HttpExchange x, Action a) throws IOException {
        try {
            a.run();
        } catch (IllegalArgumentException | java.time.format.DateTimeParseException e) {
            error(x, 400, e.getMessage());
        } catch (Exception e) {
            System.err.println("[R7-api] " + e);
            error(x, 500, "Error interno");
        } finally {
            x.close();
        }
    }

    private static boolean get(HttpExchange x) throws IOException {
        if (x.getRequestMethod().equals("GET")) return true;
        error(x, 405, "GET requerido");
        return false;
    }

    private static MonthlyBalance.Level level(Map<String, String> q) {
        return MonthlyBalance.Level.valueOf(q.getOrDefault("level", "TRANSFORMER").toUpperCase());
    }

    private static Map<String, String> query(HttpExchange x) {
        Map<String, String> q = new HashMap<>();
        String raw = x.getRequestURI().getRawQuery();
        if (raw == null) return q;
        for (String kv : raw.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) q.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8),
                    URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
        }
        return q;
    }

    private static void error(HttpExchange x, int code, String msg) throws IOException {
        reply(x, code, JSON.createObjectNode().put("error", msg));
    }

    private static void reply(HttpExchange x, int code, JsonNode body) throws IOException {
        byte[] b = JSON.writeValueAsBytes(body);
        x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        x.sendResponseHeaders(code, b.length);
        x.getResponseBody().write(b);
    }
}
