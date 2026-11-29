package co.edu.icesi.smartgrid.monolith.cod;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * {@code UserManagement} del COD: operadores, administradores, asignación de circuitos (zonas) a cada operador
 * (caso de uso "Assign Circuits and Zones to Operator") y sesiones. Las contraseñas se guardan con PBKDF2
 * (sal aleatoria por usuario); nunca en texto plano. Con PostgreSQL usa las tablas {@code cod_user} y
 * {@code cod_assignment} de la base del monolito; sin base, memoria (solo pruebas).
 */
public final class UserManagement {

    public enum Role { ADMIN, OPERATOR }

    public record CodUser(String username, Role role, Set<String> circuits) {
        /** Circuitos visibles: el administrador ve todos ({@code null}). */
        public Set<String> visibleCircuits() {
            return role == Role.ADMIN ? null : circuits;
        }
    }

    private static final Pattern USERNAME = Pattern.compile("[a-zA-Z0-9._-]{3,40}");
    private static final int ITERATIONS = 120_000;
    private static final long SESSION_HOURS = 8;

    private record Stored(String username, Role role, String hash, Set<String> circuits) {
    }

    private record Session(String username, Instant expires) {
    }

    private final Connection db; // null = memoria
    private final Map<String, Stored> memory = new LinkedHashMap<>();
    private final Map<String, Session> sessions = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    private UserManagement(Connection db) {
        this.db = db;
    }

    public static UserManagement inMemory() {
        return new UserManagement(null);
    }

    public static UserManagement jdbc(String url, String user, String password) throws SQLException {
        Connection c = DriverManager.getConnection(url, user, password);
        try (Statement s = c.createStatement()) {
            s.execute("CREATE TABLE IF NOT EXISTS cod_user (username text PRIMARY KEY, role text NOT NULL,"
                    + " password_hash text NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS cod_assignment (username text NOT NULL REFERENCES cod_user"
                    + " ON DELETE CASCADE, circuit_id text NOT NULL, PRIMARY KEY (username, circuit_id))");
        }
        c.setAutoCommit(false);
        return new UserManagement(c);
    }

    /** Crea el administrador inicial si todavía no hay usuarios (contraseña desde una variable de entorno). */
    public synchronized boolean bootstrapAdmin(String username, String password) throws SQLException {
        if (!list().isEmpty()) return false;
        create(username, password, Role.ADMIN);
        return true;
    }

    public synchronized void create(String username, String password, Role role) throws SQLException {
        if (username == null || !USERNAME.matcher(username).matches()) {
            throw new IllegalArgumentException("Usuario inválido: 3 a 40 caracteres (letras, números, . _ -)");
        }
        if (password == null || password.length() < 8) {
            throw new IllegalArgumentException("La contraseña debe tener al menos 8 caracteres");
        }
        if (find(username).isPresent()) throw new IllegalArgumentException("El usuario ya existe");
        String hash = hash(password);
        if (db == null) {
            memory.put(username, new Stored(username, role, hash, new TreeSet<>()));
            return;
        }
        try (PreparedStatement p = db.prepareStatement("INSERT INTO cod_user VALUES (?,?,?)")) {
            p.setString(1, username);
            p.setString(2, role.name());
            p.setString(3, hash);
            p.executeUpdate();
            db.commit();
        } catch (SQLException e) {
            db.rollback();
            throw e;
        }
    }

    /** Asigna los circuitos (zonas) que supervisa un operador; reemplaza la asignación anterior. */
    public synchronized void assign(String username, Set<String> circuits) throws SQLException {
        Stored u = stored(username).orElseThrow(() -> new IllegalArgumentException("Usuario desconocido"));
        if (db == null) {
            memory.put(username, new Stored(u.username(), u.role(), u.hash(), new TreeSet<>(circuits)));
            return;
        }
        try (PreparedStatement d = db.prepareStatement("DELETE FROM cod_assignment WHERE username=?");
             PreparedStatement i = db.prepareStatement("INSERT INTO cod_assignment VALUES (?,?)")) {
            d.setString(1, username);
            d.executeUpdate();
            for (String c : circuits) {
                i.setString(1, username);
                i.setString(2, c);
                i.addBatch();
            }
            i.executeBatch();
            db.commit();
        } catch (SQLException e) {
            db.rollback();
            throw e;
        }
    }

    public synchronized Optional<CodUser> find(String username) throws SQLException {
        return stored(username).map(s -> new CodUser(s.username(), s.role(), s.circuits()));
    }

    public synchronized List<CodUser> list() throws SQLException {
        List<CodUser> out = new ArrayList<>();
        if (db == null) {
            memory.values().forEach(s -> out.add(new CodUser(s.username(), s.role(), s.circuits())));
            return out;
        }
        Map<String, Set<String>> assigned = new LinkedHashMap<>();
        try (Statement s = db.createStatement();
             ResultSet rs = s.executeQuery("SELECT username, circuit_id FROM cod_assignment")) {
            while (rs.next()) assigned.computeIfAbsent(rs.getString(1), k -> new TreeSet<>()).add(rs.getString(2));
        }
        try (Statement s = db.createStatement();
             ResultSet rs = s.executeQuery("SELECT username, role FROM cod_user ORDER BY username")) {
            while (rs.next()) {
                out.add(new CodUser(rs.getString(1), Role.valueOf(rs.getString(2)),
                        assigned.getOrDefault(rs.getString(1), new TreeSet<>())));
            }
        }
        db.commit();
        return out;
    }

    /** Inicia sesión; devuelve el token de sesión, o vacío si las credenciales no son válidas. */
    public Optional<String> login(String username, String password) throws SQLException {
        Optional<Stored> s;
        synchronized (this) {
            s = stored(username);
        }
        // Se calcula el hash aunque el usuario no exista, para no revelar qué usuarios existen por el tiempo.
        boolean ok = verify(password == null ? "" : password, s.map(Stored::hash).orElse(DUMMY_HASH));
        if (s.isEmpty() || !ok) return Optional.empty();
        byte[] t = new byte[32];
        random.nextBytes(t);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(t);
        sessions.put(token, new Session(username, Instant.now().plus(SESSION_HOURS, ChronoUnit.HOURS)));
        return Optional.of(token);
    }

    public void logout(String token) {
        if (token != null) sessions.remove(token);
    }

    /** Usuario de una sesión vigente (con su asignación actual). */
    public Optional<CodUser> session(String token) throws SQLException {
        if (token == null) return Optional.empty();
        Session s = sessions.get(token);
        if (s == null) return Optional.empty();
        if (s.expires().isBefore(Instant.now())) {
            sessions.remove(token);
            return Optional.empty();
        }
        return find(s.username());
    }

    private Optional<Stored> stored(String username) throws SQLException {
        if (username == null) return Optional.empty();
        if (db == null) return Optional.ofNullable(memory.get(username));
        Set<String> circuits = new TreeSet<>();
        try (PreparedStatement p = db.prepareStatement("SELECT circuit_id FROM cod_assignment WHERE username=?")) {
            p.setString(1, username);
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) circuits.add(rs.getString(1));
            }
        }
        try (PreparedStatement p = db.prepareStatement("SELECT role, password_hash FROM cod_user WHERE username=?")) {
            p.setString(1, username);
            try (ResultSet rs = p.executeQuery()) {
                Optional<Stored> r = rs.next()
                        ? Optional.of(new Stored(username, Role.valueOf(rs.getString(1)), rs.getString(2), circuits))
                        : Optional.empty();
                db.commit();
                return r;
            }
        }
    }

    // ---------------------------------------------------------------- contraseñas (PBKDF2WithHmacSHA256)

    private static final String DUMMY_HASH;

    static {
        DUMMY_HASH = new UserManagement(null).hash("contraseña-inexistente");
    }

    String hash(String password) {
        byte[] salt = new byte[16];
        random.nextBytes(salt);
        return "pbkdf2$" + ITERATIONS + "$" + Base64.getEncoder().encodeToString(salt) + "$"
                + Base64.getEncoder().encodeToString(pbkdf2(password, salt, ITERATIONS));
    }

    static boolean verify(String password, String stored) {
        String[] p = stored.split("\\$");
        if (p.length != 4 || !p[0].equals("pbkdf2")) return false;
        byte[] salt = Base64.getDecoder().decode(p[2]);
        byte[] expected = Base64.getDecoder().decode(p[3]);
        return MessageDigest.isEqual(expected, pbkdf2(password, salt, Integer.parseInt(p[1])));
    }

    private static byte[] pbkdf2(String password, byte[] salt, int iterations) {
        try {
            PBEKeySpec spec = new PBEKeySpec(password.toCharArray(), salt, iterations, 256);
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public void close() {
        try {
            if (db != null) db.close();
        } catch (SQLException ignored) {
        }
    }
}
