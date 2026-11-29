package co.edu.icesi.smartgrid.monolith.cod;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * {@code CODController} (MVC): atiende la consola operativa del COD. La vista ({@code CODView}) es la página
 * {@code /cod/index.html}; el modelo es {@link CODModel}; el empuje en tiempo real lo hace {@link CODMonitoringObserver}
 * por Server-Sent Events. Corre en su propio puerto y con sus propios hilos, dentro del mismo proceso del monolito.
 * <pre>
 * GET  /                                  → la consola (CODView)
 * POST /cod/api/login   (username, password)        → cookie de sesión
 * POST /cod/api/logout
 * GET  /cod/api/me                        → usuario, rol y circuitos asignados
 * GET  /cod/api/grid                      → estado de sus circuitos y transformadores (zona asignada)
 * GET  /cod/api/transformers/{id}         → dispositivos del transformador y su estado
 * GET  /cod/api/stream                    → cambios en tiempo real (text/event-stream)
 * GET  /cod/api/operators                 → (ADMIN) usuarios y asignaciones
 * POST /cod/api/operators (username, password, role)   → (ADMIN) crear usuario
 * POST /cod/api/operators/{u}/circuits (circuits=MT-01,MT-02) → (ADMIN) asignar circuitos
 * </pre>
 * Las peticiones que cambian algo exigen la cabecera {@code X-COD: 1} y la cookie es {@code SameSite=Strict}
 * (protección contra CSRF).
 */
public final class CODController {

    private static final String COOKIE = "cod_session";

    private final CODModel model;
    private final CODMonitoringObserver observer;
    private final UserManagement users;
    private final boolean secureCookie;
    private HttpServer server;
    private ExecutorService executor;

    public CODController(CODModel model, CODMonitoringObserver observer, UserManagement users, boolean secureCookie) {
        this.model = model;
        this.observer = observer;
        this.users = users;
        this.secureCookie = secureCookie;
    }

    public void start(String bind, int port) throws IOException {
        server = HttpServer.create(new InetSocketAddress(bind, port), 0);
        executor = Executors.newFixedThreadPool(64); // incluye las conexiones SSE de hasta 30 operadores
        server.setExecutor(executor);
        server.createContext("/", this::route);
        server.start();
    }

    public int port() {
        return server.getAddress().getPort();
    }

    public void stop() {
        if (server != null) server.stop(1);
        if (executor != null) executor.shutdownNow();
    }

    private void route(HttpExchange x) throws IOException {
        String path = x.getRequestURI().getPath();
        String method = x.getRequestMethod();
        try {
            if (path.equals("/") || path.equals("/cod") || path.equals("/cod/") || path.equals("/cod/index.html")) {
                view(x);
                return;
            }
            if (!path.startsWith("/cod/api/")) {
                send(x, 404, "{\"error\":\"Ruta desconocida\"}");
                return;
            }
            String api = path.substring("/cod/api/".length());
            if (!method.equals("GET") && !"1".equals(x.getRequestHeaders().getFirst("X-COD"))) {
                send(x, 403, "{\"error\":\"Falta la cabecera X-COD\"}");
                return;
            }
            if (api.equals("login") && method.equals("POST")) {
                login(x);
                return;
            }
            Optional<UserManagement.CodUser> user = users.session(cookie(x));
            if (user.isEmpty()) {
                send(x, 401, "{\"error\":\"Inicie sesión\"}");
                return;
            }
            UserManagement.CodUser u = user.get();
            if (api.equals("logout") && method.equals("POST")) {
                users.logout(cookie(x));
                x.getResponseHeaders().add("Set-Cookie", COOKIE + "=; Path=/; Max-Age=0; HttpOnly; SameSite=Strict");
                send(x, 200, "{\"ok\":true}");
            } else if (api.equals("me")) {
                send(x, 200, userJson(u));
            } else if (api.equals("grid")) {
                send(x, 200, model.snapshotJson(u.visibleCircuits()));
            } else if (api.startsWith("transformers/")) {
                String id = api.substring("transformers/".length());
                TopologyCatalog.Transformer t = model.catalog().transformers().get(id);
                if (t == null || (u.visibleCircuits() != null && !u.visibleCircuits().contains(t.circuitId()))) {
                    send(x, 404, "{\"error\":\"Transformador desconocido o fuera de su zona\"}");
                } else {
                    send(x, 200, model.transformerDetailJson(id));
                }
            } else if (api.equals("stream")) {
                stream(x, u);
            } else if (api.startsWith("operators")) {
                if (u.role() != UserManagement.Role.ADMIN) {
                    send(x, 403, "{\"error\":\"Solo el administrador\"}");
                } else {
                    operators(x, api);
                }
            } else {
                send(x, 404, "{\"error\":\"Ruta desconocida\"}");
            }
        } catch (IllegalArgumentException e) {
            send(x, 400, "{\"error\":" + Json.str(e.getMessage()) + "}");
        } catch (Exception e) {
            System.err.println("[COD] " + e);
            send(x, 500, "{\"error\":\"Error interno\"}");
        } finally {
            x.close();
        }
    }

    private void view(HttpExchange x) throws IOException {
        try (InputStream in = CODController.class.getResourceAsStream("/cod/index.html")) {
            byte[] b = in.readAllBytes();
            x.getResponseHeaders().set("Content-Type", "text/html; charset=utf-8");
            x.getResponseHeaders().set("Cache-Control", "no-store");
            x.getResponseHeaders().set("X-Content-Type-Options", "nosniff");
            x.getResponseHeaders().set("X-Frame-Options", "DENY");
            x.sendResponseHeaders(200, b.length);
            x.getResponseBody().write(b);
        }
    }

    private void login(HttpExchange x) throws Exception {
        Map<String, String> f = form(x);
        Optional<String> token = users.login(f.get("username"), f.get("password"));
        if (token.isEmpty()) {
            send(x, 401, "{\"error\":\"Usuario o contraseña incorrectos\"}");
            return;
        }
        x.getResponseHeaders().add("Set-Cookie", COOKIE + "=" + token.get() + "; Path=/; HttpOnly; SameSite=Strict"
                + (secureCookie ? "; Secure" : ""));
        send(x, 200, userJson(users.find(f.get("username")).orElseThrow()));
    }

    private void operators(HttpExchange x, String api) throws Exception {
        String[] parts = api.split("/");
        String method = x.getRequestMethod();
        if (parts.length == 1 && method.equals("GET")) {
            List<String> list = new ArrayList<>();
            for (UserManagement.CodUser u : users.list()) list.add(userJson(u));
            send(x, 200, "{\"users\":" + Json.arr(list) + ",\"circuits\":" + circuitsJson() + "}");
        } else if (parts.length == 1 && method.equals("POST")) {
            Map<String, String> f = form(x);
            UserManagement.Role role = "ADMIN".equals(f.get("role")) ? UserManagement.Role.ADMIN : UserManagement.Role.OPERATOR;
            users.create(f.get("username"), f.get("password"), role);
            send(x, 201, userJson(users.find(f.get("username")).orElseThrow()));
        } else if (parts.length == 3 && parts[2].equals("circuits") && method.equals("POST")) {
            Map<String, String> f = form(x);
            Set<String> circuits = new LinkedHashSet<>();
            for (String c : f.getOrDefault("circuits", "").split(",")) {
                if (c.isBlank()) continue;
                if (!model.catalog().circuits().containsKey(c.trim())) {
                    throw new IllegalArgumentException("Circuito desconocido: " + c.trim());
                }
                circuits.add(c.trim());
            }
            users.assign(parts[1], circuits);
            send(x, 200, userJson(users.find(parts[1]).orElseThrow()));
        } else {
            send(x, 404, "{\"error\":\"Ruta desconocida\"}");
        }
    }

    /** Envía los cambios por Server-Sent Events hasta que la consola se desconecte. */
    private void stream(HttpExchange x, UserManagement.CodUser u) throws IOException {
        x.getResponseHeaders().set("Content-Type", "text/event-stream; charset=utf-8");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(200, 0);
        CODMonitoringObserver.Subscriber s = observer.subscribe(u.visibleCircuits());
        OutputStream out = x.getResponseBody();
        try {
            out.write("retry: 3000\n\n".getBytes(StandardCharsets.UTF_8));
            out.flush();
            while (!s.overflowed()) {
                String msg = s.next(15_000);
                if (msg == null) {
                    out.write((": latido " + model.datagrams() + "\n\n").getBytes(StandardCharsets.UTF_8));
                } else {
                    StringBuilder b = new StringBuilder("event: change\ndata: ").append(msg).append("\n\n");
                    for (int i = 0; i < 200 && (msg = s.next(0)) != null; i++) {
                        b.append("event: change\ndata: ").append(msg).append("\n\n");
                    }
                    out.write(b.toString().getBytes(StandardCharsets.UTF_8));
                }
                out.flush();
            }
        } catch (IOException | InterruptedException e) {
            // la consola cerró la conexión
        } finally {
            observer.unsubscribe(s);
        }
    }

    private String userJson(UserManagement.CodUser u) {
        Map<String, String> f = new LinkedHashMap<>();
        f.put("username", Json.str(u.username()));
        f.put("role", Json.str(u.role().name()));
        f.put("circuits", Json.strArr(u.role() == UserManagement.Role.ADMIN
                ? model.catalog().circuits().keySet() : u.circuits()));
        return Json.obj(f);
    }

    private String circuitsJson() {
        List<String> l = new ArrayList<>();
        for (TopologyCatalog.Circuit c : model.catalog().circuits().values()) {
            l.add("{\"id\":" + Json.str(c.id()) + ",\"name\":" + Json.str(c.name()) + ",\"zone\":" + Json.str(c.zone()) + "}");
        }
        return Json.arr(l);
    }

    private static String cookie(HttpExchange x) {
        List<String> h = x.getRequestHeaders().get("Cookie");
        if (h == null) return null;
        for (String line : h) {
            for (String part : line.split(";")) {
                String p = part.trim();
                if (p.startsWith(COOKIE + "=")) return p.substring(COOKIE.length() + 1);
            }
        }
        return null;
    }

    private static Map<String, String> form(HttpExchange x) throws IOException {
        String body = new String(x.getRequestBody().readNBytes(8192), StandardCharsets.UTF_8);
        Map<String, String> f = new HashMap<>();
        for (String kv : body.split("&")) {
            int i = kv.indexOf('=');
            if (i > 0) {
                f.put(URLDecoder.decode(kv.substring(0, i), StandardCharsets.UTF_8),
                        URLDecoder.decode(kv.substring(i + 1), StandardCharsets.UTF_8));
            }
        }
        return f;
    }

    private static void send(HttpExchange x, int code, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        x.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        x.getResponseHeaders().set("Cache-Control", "no-store");
        x.sendResponseHeaders(code, b.length);
        x.getResponseBody().write(b);
    }

    static List<String> list(String... s) {
        return Arrays.asList(s);
    }
}
