package co.edu.icesi.smartgrid.monolith.cod;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Consola del COD por HTTP con topología SINTÉTICA: inicio de sesión, asignación de zona por el administrador,
 * vista restringida del operador, empuje en tiempo real (SSE) y protecciones (401, 403, CSRF).
 */
class CODControllerTest {

    private CODModel model;
    private CODController controller;
    private String base;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

    @BeforeEach
    void start() throws Exception {
        TopologyCatalog c = TopologyCatalog.load(Path.of(getClass().getResource("/cod-topologia/circuitos.csv").toURI()).getParent());
        model = new CODModel(c);
        CODMonitoringObserver observer = new CODMonitoringObserver();
        model.addListener(observer);
        UserManagement users = UserManagement.inMemory();
        users.bootstrapAdmin("admin", "clave-admin-prueba");
        controller = new CODController(model, observer, users, false);
        controller.start("127.0.0.1", 0);
        base = "http://127.0.0.1:" + controller.port();
    }

    @AfterEach
    void stop() {
        controller.stop();
    }

    @Test
    void operatorSeesOnlyAssignedZoneAndReceivesChangesLive() throws Exception {
        assertEquals(401, get("/cod/api/grid", null).statusCode());
        assertEquals(401, post("/cod/api/login", null, "username=admin&password=mala").statusCode());
        assertTrue(get("/", null).body().contains("COD · Estado de la red"));

        String admin = login("admin", "clave-admin-prueba");
        assertEquals(403, http.send(HttpRequest.newBuilder(URI.create(base + "/cod/api/operators"))
                .header("Cookie", admin).POST(HttpRequest.BodyPublishers.ofString("username=x")).build(),
                HttpResponse.BodyHandlers.ofString()).statusCode(), "sin X-COD se rechaza (CSRF)");
        assertEquals(201, post("/cod/api/operators", admin, "username=op1&password=clave-op1-123&role=OPERATOR").statusCode());
        assertEquals(400, post("/cod/api/operators", admin, "username=op2&password=corta").statusCode());
        assertEquals(400, post("/cod/api/operators/op1/circuits", admin, "circuits=NO-EXISTE").statusCode());
        assertEquals(200, post("/cod/api/operators/op1/circuits", admin, "circuits=C-2").statusCode());

        String op = login("op1", "clave-op1-123");
        assertEquals(403, get("/cod/api/operators", op).statusCode(), "un operador no administra usuarios");
        String grid = get("/cod/api/grid", op).body();
        assertTrue(grid.contains("\"id\":\"TC\""));
        assertFalse(grid.contains("\"id\":\"TA\""));
        assertEquals(404, get("/cod/api/transformers/TA", op).statusCode(), "transformador fuera de su zona");
        assertTrue(get("/cod/api/transformers/TC", op).body().contains("\"id\":\"M4\""));

        // Tiempo real: el operador de C-2 recibe el cambio de C-2 y no el de C-1.
        HttpRequest sse = HttpRequest.newBuilder(URI.create(base + "/cod/api/stream")).header("Cookie", op).GET().build();
        HttpResponse<java.io.InputStream> stream = http.send(sse, HttpResponse.BodyHandlers.ofInputStream());
        assertEquals(200, stream.statusCode());
        BufferedReader r = new BufferedReader(new InputStreamReader(stream.body(), StandardCharsets.UTF_8));
        CompletableFuture<String> firstData = CompletableFuture.supplyAsync(() -> {
            try {
                String line;
                while ((line = r.readLine()) != null) if (line.startsWith("data: ")) return line;
                return null;
            } catch (Exception e) {
                return null;
            }
        });
        Thread.sleep(300);
        model.apply("M1", "TA", LocalDateTime.of(2026, 11, 29, 10, 0), "TAMPER_ALARM");   // C-1: no le llega
        model.apply("M4", "TC", LocalDateTime.of(2026, 11, 29, 10, 0), "LAST_GASP");      // C-2: sí
        String data = firstData.get(10, TimeUnit.SECONDS);
        assertTrue(data.contains("\"deviceId\":\"M4\""), data);
        assertTrue(data.contains("\"transformerState\":\"CORTE\""), data);
        stream.body().close();

        assertEquals(200, post("/cod/api/logout", op, "").statusCode());
        assertEquals(401, get("/cod/api/me", op).statusCode());
    }

    private String login(String u, String p) throws Exception {
        HttpResponse<String> r = post("/cod/api/login", null, "username=" + u + "&password=" + p);
        assertEquals(200, r.statusCode(), r.body());
        String setCookie = r.headers().firstValue("Set-Cookie").orElseThrow();
        assertTrue(setCookie.contains("HttpOnly") && setCookie.contains("SameSite=Strict"));
        return setCookie.split(";")[0];
    }

    private HttpResponse<String> get(String path, String cookie) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).GET();
        if (cookie != null) b.header("Cookie", cookie);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    private HttpResponse<String> post(String path, String cookie, String form) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create(base + path)).header("X-COD", "1")
                .header("Content-Type", "application/x-www-form-urlencoded").POST(HttpRequest.BodyPublishers.ofString(form));
        if (cookie != null) b.header("Cookie", cookie);
        return http.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }
}
