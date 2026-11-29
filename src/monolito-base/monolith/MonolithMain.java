package co.edu.icesi.smartgrid.monolith;
import com.sun.net.httpserver.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
public final class MonolithMain {
    private static final Set<String> EVENTS = Set.of("NORMAL", "VOLTAGE_SAG", "TAMPER_ALARM", "OVERLOAD", "LAST_GASP");
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);
    public static void main(String[] args) throws Exception {
        if (args.length == 2 && args[0].equals("r7")) {
            var result = new R7Integration().run(Path.of(args[1]));
            System.out.println("R7: " + result.transformerMonthly().size() + " balances por transformador");
            return;
        }
        String url = System.getenv().getOrDefault("AMI_DB_URL", "jdbc:postgresql://localhost:5432/smartgrid");
        String user = System.getenv().getOrDefault("AMI_DB_USER", "smartgrid");
        String pass = Objects.requireNonNull(System.getenv("AMI_DB_PASSWORD"), "Configura AMI_DB_PASSWORD");
        Connection db = DriverManager.getConnection(url,user,pass);
        try (Statement s=db.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS ami_reading (message_id text PRIMARY KEY, meter_id text NOT NULL, transformer_id text NOT NULL, measured_at timestamp NOT NULL, voltage double precision NOT NULL, power double precision NOT NULL, energy double precision NOT NULL, event_code text NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS ami_state (meter_id text PRIMARY KEY, transformer_id text NOT NULL, measured_at timestamp NOT NULL, event_code text NOT NULL)");
        }
        db.setAutoCommit(false);
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",8080),0);
        server.setExecutor(java.util.concurrent.Executors.newSingleThreadExecutor());
        server.createContext("/telemetry", x -> {
            try {
                if (!x.getRequestMethod().equals("POST")) { reply(x,405,"POST required"); return; }
                String id=x.getRequestHeaders().getFirst("X-Message-Id");
                String[] f=new String(x.getRequestBody().readNBytes(4097),StandardCharsets.UTF_8).strip().split(",",-1);
                if(id==null || id.isBlank() || id.length()>128 || f.length!=7 || f[0].isBlank() || f[1].isBlank() || !EVENTS.contains(f[6])) throw new IllegalArgumentException();
                LocalDateTime ts=LocalDateTime.parse(f[2],FORMAT);
                double v=Double.parseDouble(f[3]), p=Double.parseDouble(f[4]), e=Double.parseDouble(f[5]);
                if(!Double.isFinite(v)||!Double.isFinite(p)||!Double.isFinite(e)||v<0||p<0||e<0) throw new IllegalArgumentException();
                int inserted;
                try(PreparedStatement s=db.prepareStatement("INSERT INTO ami_reading VALUES (?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING")) {
                    s.setString(1,id); s.setString(2,f[0]); s.setString(3,f[1]); s.setObject(4,ts); s.setDouble(5,v); s.setDouble(6,p); s.setDouble(7,e); s.setString(8,f[6]); inserted=s.executeUpdate();
                }
                if(inserted==1) try(PreparedStatement s=db.prepareStatement("INSERT INTO ami_state VALUES (?,?,?,?) ON CONFLICT (meter_id) DO UPDATE SET transformer_id=EXCLUDED.transformer_id, measured_at=EXCLUDED.measured_at, event_code=EXCLUDED.event_code WHERE ami_state.measured_at <= EXCLUDED.measured_at")) {
                    s.setString(1,f[0]); s.setString(2,f[1]); s.setObject(3,ts); s.setString(4,f[6]); s.executeUpdate();
                }
                db.commit(); reply(x,200,inserted==1?"persisted":"duplicate");
            } catch(IllegalArgumentException | DateTimeException ex) { rollback(db); reply(x,400,"invalid datagram"); }
              catch(SQLException ex) { rollback(db); reply(x,503,"persistence unavailable"); }
            finally { x.close(); }
        });
        server.start(); System.out.println("Monolith: http://127.0.0.1:8080/telemetry");
    }
    private static void rollback(Connection db) {try {db.rollback();} catch(SQLException e){System.err.println(e.getMessage());}}
    private static void reply(HttpExchange x,int code,String body) throws java.io.IOException { byte[] b=body.getBytes(StandardCharsets.UTF_8); x.sendResponseHeaders(code,b.length); x.getResponseBody().write(b); }
}
