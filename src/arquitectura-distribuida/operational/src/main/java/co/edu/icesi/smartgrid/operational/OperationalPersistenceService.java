package co.edu.icesi.smartgrid.operational;

import com.sun.net.httpserver.HttpServer;

import java.net.InetSocketAddress;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.concurrent.Executors;

/**
 * {@code OperationalPersistenceService} (OperationalDataNode): única puerta a la BD operativa. Guarda cada mensaje en
 * una transacción con su efecto (telemetría, estado de la red, alerta, outbox o reporte de campo) y la marca de
 * idempotencia ({@link IdempotencyGuard}). Lo llaman los workers por HTTP ({@code POST /persist}).
 */
public final class OperationalPersistenceService {

    /** Una conexión por hilo del servidor HTTP, reutilizada (antes se abría una por mensaje). */
    private static final ThreadLocal<Connection> CONNECTION = new ThreadLocal<>();

    static Connection db() throws SQLException {
        Connection c = CONNECTION.get();
        if (c != null && c.isValid(2)) return c;
        if (c != null) {
            try {
                c.close();
            } catch (SQLException ignored) {
            }
        }
        c = DriverManager.getConnection(Broker.required("AMI_DB_URL"), Broker.required("AMI_DB_USER"),
                Broker.required("AMI_DB_PASSWORD"));
        c.setAutoCommit(false);
        CONNECTION.set(c);
        return c;
    }

    /**
     * Crea las tablas. Reintenta la conexión: al arrancar por primera vez, la imagen de PostgreSQL levanta un servidor
     * temporal y lo reinicia, y el chequeo de salud puede dar "sano" antes de que el definitivo acepte conexiones.
     */
    static void init() throws Exception {
        for (int attempt = 1; ; attempt++) {
            try {
                Connection c = db();
                try (var s = c.createStatement()) {
                    s.execute("CREATE TABLE IF NOT EXISTS processed_messages(id text primary key, payload text not null, kind text not null, persisted_at timestamptz default clock_timestamp())");
                    s.execute("CREATE TABLE IF NOT EXISTS telemetry(id text primary key, meter_id text, transformer_id text, measured_at timestamp, voltage double precision, power double precision, energy double precision, event_code text)");
                    s.execute("CREATE TABLE IF NOT EXISTS grid_state(meter_id text primary key, transformer_id text, measured_at timestamp, event_code text)");
                    s.execute("CREATE TABLE IF NOT EXISTS alerts(id text primary key, transformer_id text, category text, priority text, status text)");
                    s.execute("CREATE TABLE IF NOT EXISTS field_reports(id text primary key, report_id text unique, reported_at timestamp, technician text, transformer_id text, meter_id text, event_type text, priority text, status text)");
                    s.execute("CREATE TABLE IF NOT EXISTS state_outbox(id text primary key, transformer_id text, event_code text, created_at timestamptz default clock_timestamp())");
                }
                c.commit();
                System.out.println("[persistencia] BD operativa lista (intento " + attempt + ")");
                return;
            } catch (SQLException e) {
                CONNECTION.remove();
                if (attempt >= 60) throw e;
                System.err.println("[persistencia] BD no disponible (intento " + attempt + "): " + e.getMessage());
                Thread.sleep(2000);
            }
        }
    }

    static boolean save(DatagramValidator.Message m) throws SQLException {
        Connection c = db();
        try {
            String[] f = m.payload().split(",", -1);
            if (!IdempotencyGuard.claim(c, m)) {
                c.commit();
                return false;
            }
            if (m.kind().equals("field")) {
                try (var s = c.prepareStatement("INSERT INTO field_reports VALUES (?,?,?,?,?,?,?,?,?)")) {
                    s.setString(1, m.id());
                    s.setString(2, f[0]);
                    s.setObject(3, LocalDateTime.parse(f[1], DatagramValidator.TS));
                    for (int i = 2; i < 8; i++) s.setString(i + 2, f[i]);
                    s.executeUpdate();
                }
                StrategyRegistry.Classification a = EventProcessor.process(m);
                insertAlert(c, m.id(), f[3], a);
            } else {
                var ts = LocalDateTime.parse(f[2], DatagramValidator.TS);
                try (var s = c.prepareStatement("INSERT INTO telemetry VALUES (?,?,?,?,?,?,?,?)")) {
                    s.setString(1, m.id());
                    s.setString(2, f[0]);
                    s.setString(3, f[1]);
                    s.setObject(4, ts);
                    for (int i = 3; i <= 5; i++) s.setDouble(i + 2, Double.parseDouble(f[i]));
                    s.setString(8, f[6]);
                    s.executeUpdate();
                }
                int updated;
                try (var s = c.prepareStatement("INSERT INTO grid_state VALUES (?,?,?,?) ON CONFLICT(meter_id) DO UPDATE SET transformer_id=excluded.transformer_id, measured_at=excluded.measured_at, event_code=excluded.event_code WHERE grid_state.measured_at < excluded.measured_at")) {
                    s.setString(1, f[0]);
                    s.setString(2, f[1]);
                    s.setObject(3, ts);
                    s.setString(4, f[6]);
                    updated = s.executeUpdate();
                }
                if (!f[6].equals("NORMAL")) insertAlert(c, m.id(), f[1], EventProcessor.process(m));
                if (updated > 0) {
                    try (var s = c.prepareStatement("INSERT INTO state_outbox(id,transformer_id,event_code) VALUES (?,?,?)")) {
                        s.setString(1, m.id());
                        s.setString(2, f[1]);
                        s.setString(3, f[6]);
                        s.executeUpdate();
                    }
                }
            }
            c.commit();
            return true;
        } catch (SQLException | RuntimeException e) {
            try {
                c.rollback();
            } catch (SQLException r) {
                e.addSuppressed(r);
            }
            throw e;
        }
    }

    private static void insertAlert(Connection c, String id, String transformer, StrategyRegistry.Classification a)
            throws SQLException {
        try (var s = c.prepareStatement("INSERT INTO alerts VALUES (?,?,?,?,?)")) {
            s.setString(1, id);
            s.setString(2, transformer);
            s.setString(3, a.category());
            s.setString(4, a.priority());
            s.setString(5, "REGISTRADO");
            s.executeUpdate();
        }
    }

    public static void main(String[] args) throws Exception {
        init();
        var server = HttpServer.create(new InetSocketAddress("0.0.0.0", 8080), 0);
        server.setExecutor(Executors.newFixedThreadPool(32)); // 2 workers × 16 mensajes en paralelo
        server.createContext("/persist", x -> {
            try {
                if (!x.getRequestMethod().equals("POST")) {
                    HttpSupport.reply(x, 405, "POST");
                    return;
                }
                var m = DatagramValidator.validate(x.getRequestHeaders().getFirst("X-Message-Id"),
                        x.getRequestHeaders().getFirst("X-Message-Kind"), HttpSupport.body(x));
                HttpSupport.reply(x, 200, save(m) ? "persisted" : "duplicate");
            } catch (IllegalArgumentException | java.time.DateTimeException e) {
                HttpSupport.reply(x, 400, "invalid");
            } catch (Exception e) {
                System.err.println("[persistencia] " + e);
                HttpSupport.reply(x, 503, "db unavailable");
            } finally {
                x.close();
            }
        });
        server.createContext("/metrics", x -> {
            try {
                Connection c = db();
                try (var s = c.createStatement(); var r = s.executeQuery("SELECT (SELECT count(*) FROM telemetry),"
                        + "(SELECT count(*) FROM alerts),(SELECT count(*) FROM field_reports),"
                        + "(SELECT count(*) FROM processed_messages),(SELECT count(*) FROM state_outbox)")) {
                    r.next();
                    String body = "telemetry=" + r.getLong(1) + " alerts=" + r.getLong(2) + " field=" + r.getLong(3)
                            + " unique=" + r.getLong(4) + " outbox=" + r.getLong(5);
                    c.commit();
                    HttpSupport.reply(x, 200, body);
                }
            } catch (Exception e) {
                HttpSupport.reply(x, 503, "db unavailable");
            } finally {
                x.close();
            }
        });
        server.createContext("/health", x -> {
            try {
                HttpSupport.reply(x, 200, "persistence running");
            } finally {
                x.close();
            }
        });
        server.start();
        System.out.println("[persistencia] escuchando en :8080");
    }
}
