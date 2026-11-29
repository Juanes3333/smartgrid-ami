package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.analytics.app.EnergyLossAnalysisService;
import co.edu.icesi.smartgrid.analytics.balance.BalanceFlag;
import co.edu.icesi.smartgrid.analytics.balance.CriticalityClassifier;
import co.edu.icesi.smartgrid.analytics.balance.MonthlyBalance;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Types;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * {@link MonthlyBalanceRepository} sobre PostgreSQL (esquema {@code monthly_balance} del {@code HistoricalDataNode}).
 * Las columnas son las mismas de {@code transformer_monthly.csv} y {@code transformer_summary.csv}. Cada análisis
 * se guarda en una sola transacción; volver a guardarlo reemplaza sus filas (idempotente).
 * Conexión: {@code AMI_HISTDB_URL}, {@code AMI_HISTDB_USER} y {@code AMI_HISTDB_PASSWORD} (sin credenciales en archivos).
 */
public final class JdbcMonthlyBalanceRepository implements MonthlyBalanceRepository {

    private final Connection db;

    public JdbcMonthlyBalanceRepository(String url, String user, String password) throws SQLException {
        db = DriverManager.getConnection(url, user, password);
        try (Statement s = db.createStatement()) {
            s.execute("CREATE SCHEMA IF NOT EXISTS monthly_balance");
            s.execute("CREATE TABLE IF NOT EXISTS monthly_balance.analysis (analysis_id text PRIMARY KEY,"
                    + " saved_at timestamptz NOT NULL DEFAULT clock_timestamp(), months text NOT NULL,"
                    + " rows_read bigint NOT NULL)");
            s.execute("CREATE TABLE IF NOT EXISTS monthly_balance.balance (analysis_id text NOT NULL"
                    + " REFERENCES monthly_balance.analysis ON DELETE CASCADE, level text NOT NULL, ord int NOT NULL,"
                    + " entity_id text NOT NULL, circuit_id text, month text NOT NULL, macro_kwh double precision,"
                    + " meters_kwh double precision NOT NULL, meters_with_data int NOT NULL, meters_expected int NOT NULL,"
                    + " loss_kwh double precision, loss_pct double precision, flags text NOT NULL,"
                    + " PRIMARY KEY (analysis_id, level, entity_id, month))");
            s.execute("CREATE TABLE IF NOT EXISTS monthly_balance.entity_summary (analysis_id text NOT NULL"
                    + " REFERENCES monthly_balance.analysis ON DELETE CASCADE, level text NOT NULL, rank int NOT NULL,"
                    + " entity_id text NOT NULL, circuit_id text, months_with_pct int NOT NULL,"
                    + " total_macro_kwh double precision NOT NULL, total_loss_kwh double precision NOT NULL,"
                    + " annual_loss_pct double precision, max_monthly_loss_pct double precision,"
                    + " months_above_threshold int NOT NULL, max_consecutive_months_above int NOT NULL, critical boolean,"
                    + " PRIMARY KEY (analysis_id, level, entity_id))");
        }
        db.setAutoCommit(false);
    }

    @Override
    public synchronized void save(String analysisId, EnergyLossAnalysisService.Result r) throws SQLException {
        try {
            try (PreparedStatement d = db.prepareStatement("DELETE FROM monthly_balance.analysis WHERE analysis_id=?")) {
                d.setString(1, analysisId);
                d.executeUpdate();
            }
            try (PreparedStatement a = db.prepareStatement(
                    "INSERT INTO monthly_balance.analysis (analysis_id, months, rows_read) VALUES (?,?,?)")) {
                a.setString(1, analysisId);
                a.setString(2, r.months().toString());
                a.setLong(3, r.rowsRead());
                a.executeUpdate();
            }
            try (PreparedStatement b = db.prepareStatement(
                    "INSERT INTO monthly_balance.balance VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                insertMonthly(b, analysisId, r.transformerMonthly());
                insertMonthly(b, analysisId, r.circuitMonthly());
                b.executeBatch();
            }
            try (PreparedStatement s = db.prepareStatement(
                    "INSERT INTO monthly_balance.entity_summary VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)")) {
                insertSummary(s, analysisId, r.transformerSummary());
                insertSummary(s, analysisId, r.circuitSummary());
                s.executeBatch();
            }
            db.commit();
        } catch (SQLException e) {
            try {
                db.rollback();
            } catch (SQLException r2) {
                e.addSuppressed(r2);
            }
            throw e;
        }
    }

    private static void insertMonthly(PreparedStatement p, String id, List<MonthlyBalance> list) throws SQLException {
        int ord = 0;
        for (MonthlyBalance b : list) {
            p.setString(1, id);
            p.setString(2, b.level().name());
            p.setInt(3, ord++);
            p.setString(4, b.entityId());
            p.setString(5, b.circuitId());
            p.setString(6, b.month().toString());
            setDouble(p, 7, b.macroKwh());
            p.setDouble(8, b.metersKwh());
            p.setInt(9, b.metersWithData());
            p.setInt(10, b.metersExpected());
            setDouble(p, 11, b.lossKwh());
            setDouble(p, 12, b.lossPct());
            p.setString(13, String.join("|", new TreeSet<>(b.flags().stream().map(Enum::name).toList())));
            p.addBatch();
        }
    }

    private static void insertSummary(PreparedStatement p, String id, List<CriticalityClassifier.Summary> list)
            throws SQLException {
        int rank = 1;
        for (CriticalityClassifier.Summary s : list) {
            p.setString(1, id);
            p.setString(2, s.level().name());
            p.setInt(3, rank++);
            p.setString(4, s.entityId());
            p.setString(5, s.circuitId());
            p.setInt(6, s.monthsWithPct());
            p.setDouble(7, s.totalMacroKwh());
            p.setDouble(8, s.totalLossKwh());
            setDouble(p, 9, s.annualLossPct());
            setDouble(p, 10, s.maxMonthlyLossPct());
            p.setInt(11, s.monthsAboveThreshold());
            p.setInt(12, s.maxConsecutiveMonthsAbove());
            if (s.critical() == null) p.setNull(13, Types.BOOLEAN);
            else p.setBoolean(13, s.critical());
            p.addBatch();
        }
    }

    @Override
    public synchronized Optional<String> latestAnalysisId() throws SQLException {
        try (Statement s = db.createStatement();
             ResultSet rs = s.executeQuery(
                     "SELECT analysis_id FROM monthly_balance.analysis ORDER BY saved_at DESC LIMIT 1")) {
            Optional<String> id = rs.next() ? Optional.of(rs.getString(1)) : Optional.empty();
            db.commit();
            return id;
        }
    }

    @Override
    public synchronized boolean exists(String analysisId) throws SQLException {
        try (PreparedStatement p = db.prepareStatement("SELECT 1 FROM monthly_balance.analysis WHERE analysis_id=?")) {
            p.setString(1, analysisId);
            try (ResultSet rs = p.executeQuery()) {
                boolean found = rs.next();
                db.commit();
                return found;
            }
        }
    }

    @Override
    public synchronized List<MonthlyBalance> monthly(String analysisId, MonthlyBalance.Level level, YearMonth month)
            throws SQLException {
        String sql = "SELECT entity_id, circuit_id, month, macro_kwh, meters_kwh, meters_with_data, meters_expected,"
                + " loss_kwh, loss_pct, flags FROM monthly_balance.balance WHERE analysis_id=? AND level=?"
                + (month == null ? "" : " AND month=?") + " ORDER BY ord";
        List<MonthlyBalance> out = new ArrayList<>();
        try (PreparedStatement p = db.prepareStatement(sql)) {
            p.setString(1, analysisId);
            p.setString(2, level.name());
            if (month != null) p.setString(3, month.toString());
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) {
                    Set<BalanceFlag> flags = EnumSet.noneOf(BalanceFlag.class);
                    for (String f : rs.getString(10).split("[|]")) {
                        if (!f.isEmpty()) flags.add(BalanceFlag.valueOf(f));
                    }
                    out.add(new MonthlyBalance(level, rs.getString(1), rs.getString(2), YearMonth.parse(rs.getString(3)),
                            getDouble(rs, 4), rs.getDouble(5), rs.getInt(6), rs.getInt(7), getDouble(rs, 8),
                            getDouble(rs, 9), flags));
                }
            }
        }
        db.commit();
        return out;
    }

    @Override
    public synchronized List<CriticalityClassifier.Summary> ranking(String analysisId, MonthlyBalance.Level level)
            throws SQLException {
        List<CriticalityClassifier.Summary> out = new ArrayList<>();
        try (PreparedStatement p = db.prepareStatement("SELECT entity_id, circuit_id, months_with_pct, total_macro_kwh,"
                + " total_loss_kwh, annual_loss_pct, max_monthly_loss_pct, months_above_threshold,"
                + " max_consecutive_months_above, critical FROM monthly_balance.entity_summary"
                + " WHERE analysis_id=? AND level=? ORDER BY rank")) {
            p.setString(1, analysisId);
            p.setString(2, level.name());
            try (ResultSet rs = p.executeQuery()) {
                while (rs.next()) {
                    boolean crit = rs.getBoolean(10);
                    Boolean critical = rs.wasNull() ? null : crit;
                    out.add(new CriticalityClassifier.Summary(level, rs.getString(1), rs.getString(2), rs.getInt(3),
                            rs.getDouble(4), rs.getDouble(5), getDouble(rs, 6), getDouble(rs, 7), rs.getInt(8),
                            rs.getInt(9), critical));
                }
            }
        }
        db.commit();
        return out;
    }

    @Override
    public synchronized void close() throws SQLException {
        db.close();
    }

    private static void setDouble(PreparedStatement p, int i, Double v) throws SQLException {
        if (v == null) p.setNull(i, Types.DOUBLE);
        else p.setDouble(i, v);
    }

    private static Double getDouble(ResultSet rs, int i) throws SQLException {
        double v = rs.getDouble(i);
        return rs.wasNull() ? null : v;
    }
}
