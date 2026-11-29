package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.AnalysisConfig;
import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@code EnergyReportService} e {@code IAnalisysJob} por HTTP, sin broker: un resultado SINTÉTICO guardado en el
 * repositorio en memoria se consulta por las rutas de la API. Solicitar un año que no está en el histórico
 * responde 400 (la validación ocurre antes de usar el broker).
 */
class EnergyReportApiTest {

    private static final ObjectMapper JSON = new ObjectMapper();
    private final HttpClient http = HttpClient.newHttpClient();
    private HttpServer server;

    @TempDir
    Path dir;

    @AfterEach
    void stop() {
        if (server != null) server.stop(0);
    }

    @Test
    void queriesStoredResultsAndValidatesRequests() throws Exception {
        Files.writeString(dir.resolve("topology.csv"), String.join("\n", "meter_id,transformer_id,circuit_id,device_type",
                "MAC1,T1,C1,MACRO", "m1,T1,C1,SMART", "MAC2,T2,C1,MACRO", "m2,T2,C1,SMART", ""));
        Files.writeString(dir.resolve("telemetria.csv"), String.join("\n",
                "meter_id,transformer_id,timestamp,v,p,energia_acumulada_kwh,e",
                "MAC1,T1,2025-01-01 00:00:00,1,1,0,N", "MAC1,T1,2025-01-31 00:00:00,1,1,100,N",
                "m1,T1,2025-01-01 00:00:00,1,1,0,N", "m1,T1,2025-01-31 00:00:00,1,1,60,N",
                "MAC2,T2,2025-01-01 00:00:00,1,1,0,N", "MAC2,T2,2025-01-31 00:00:00,1,1,50,N",
                "m2,T2,2025-01-01 00:00:00,1,1,0,N", "m2,T2,2025-01-31 00:00:00,1,1,49,N", ""));
        Properties p = new Properties();
        p.setProperty("readings.paths", "telemetria.csv");
        p.setProperty("readings.column.device", "meter_id");
        p.setProperty("readings.column.timestamp", "timestamp");
        p.setProperty("readings.column.energy", "energia_acumulada_kwh");
        p.setProperty("readings.energy.unit", "KWH");
        p.setProperty("readings.energy.semantics", "CUMULATIVE");
        p.setProperty("time.zone", "UTC");
        p.setProperty("topology.relations", "smart,macro,trafo");
        for (String[] r : new String[][]{{"smart", "METER_TO_TRANSFORMER", "SMART"}, {"macro", "MACRO_TO_TRANSFORMER", "MACRO"}}) {
            p.setProperty("topology." + r[0] + ".file", "topology.csv");
            p.setProperty("topology." + r[0] + ".kind", r[1]);
            p.setProperty("topology." + r[0] + ".column.child", "meter_id");
            p.setProperty("topology." + r[0] + ".column.parent", "transformer_id");
            p.setProperty("topology." + r[0] + ".filter.column", "device_type");
            p.setProperty("topology." + r[0] + ".filter.value", r[2]);
        }
        p.setProperty("topology.trafo.file", "topology.csv");
        p.setProperty("topology.trafo.kind", "TRANSFORMER_TO_CIRCUIT");
        p.setProperty("topology.trafo.column.child", "transformer_id");
        p.setProperty("topology.trafo.column.parent", "circuit_id");
        p.setProperty("criticality.thresholdPct", "30"); // SOLO PRUEBA
        p.setProperty("output.dir", "out");
        Path cfgFile = dir.resolve("r7.properties");
        try (var w = Files.newBufferedWriter(cfgFile)) {
            p.store(w, null);
        }
        AnalysisConfig cfg = AnalysisConfig.load(cfgFile);
        EnergyLossAnalysisService.Result r = new EnergyLossAnalysisService().run(cfg, null);

        InMemoryMonthlyBalanceRepository repo = new InMemoryMonthlyBalanceRepository();
        repo.save("a-1", r);
        AnalysisJobService jobs = new AnalysisJobService(cfgFile, null, repo, "0", 1);
        server = AnalyticsHttpApi.start("127.0.0.1", 0, jobs, new EnergyReportService(repo));
        String base = "http://127.0.0.1:" + server.getAddress().getPort();

        JsonNode b = get(base + "/api/balances?level=transformer&month=2025-01", 200);
        assertEquals("a-1", b.get("analysisId").asText());
        assertEquals(2, b.get("balances").size());
        JsonNode t1 = b.get("balances").get(0);              // mayor % primero: T1 = 40 %
        assertEquals("T1", t1.get("entityId").asText());
        assertEquals(40.0, t1.get("lossPct").asDouble(), 1e-9);

        JsonNode crit = get(base + "/api/ranking?level=TRANSFORMER&criticalOnly=true", 200);
        assertTrue(crit.get("criticalityThresholdConfigured").asBoolean());
        assertEquals(1, crit.get("ranking").size());
        assertEquals("T1", crit.get("ranking").get(0).get("entityId").asText());

        assertEquals("COMPLETED", get(base + "/api/analyses/a-1", 200).get("status").asText());
        JsonNode res = get(base + "/api/analyses/a-1/results", 200);
        assertEquals(2, res.get("transformers").size());
        assertEquals(1, res.get("circuits").size());

        get(base + "/api/analyses/desconocido", 404);
        get(base + "/api/balances?analysisId=desconocido", 404);
        get(base + "/api/balances?level=NIVEL", 400);
        assertEquals(400, post(base + "/api/analyses", "{\"year\":2019}"));
        assertEquals(400, post(base + "/api/analyses", "{}"));
    }

    private JsonNode get(String url, int expected) throws Exception {
        HttpResponse<String> res = http.send(HttpRequest.newBuilder(URI.create(url)).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertEquals(expected, res.statusCode(), url + " → " + res.body());
        return JSON.readTree(res.body());
    }

    private int post(String url, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(url)).POST(HttpRequest.BodyPublishers.ofString(body)).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode();
    }
}
