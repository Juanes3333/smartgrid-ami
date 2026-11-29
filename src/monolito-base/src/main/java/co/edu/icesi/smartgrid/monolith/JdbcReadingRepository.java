package co.edu.icesi.smartgrid.monolith;
import java.sql.*;
public final class JdbcReadingRepository implements ReadingRepository {
    private final Connection db;
    public JdbcReadingRepository(String url,String user,String password) throws SQLException {
        db=DriverManager.getConnection(url,user,password);
        try {try(Statement s=db.createStatement()) {
            s.executeUpdate("CREATE TABLE IF NOT EXISTS ami_reading (message_id text PRIMARY KEY, meter_id text NOT NULL, transformer_id text NOT NULL, measured_at timestamp NOT NULL, voltage double precision NOT NULL, power double precision NOT NULL, energy double precision NOT NULL, event_code text NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS ami_state (meter_id text PRIMARY KEY, transformer_id text NOT NULL, measured_at timestamp NOT NULL, event_code text NOT NULL)");
        } db.setAutoCommit(false);} catch(SQLException e){db.close();throw e;}
    }
    public boolean save(Datagram d) throws SQLException {
        try {
            int inserted;
            try(PreparedStatement s=db.prepareStatement("INSERT INTO ami_reading VALUES (?,?,?,?,?,?,?,?) ON CONFLICT DO NOTHING")) {
                s.setString(1,d.id());s.setString(2,d.meter());s.setString(3,d.transformer());s.setObject(4,d.timestamp());s.setDouble(5,d.voltage());s.setDouble(6,d.power());s.setDouble(7,d.energy());s.setString(8,d.event());inserted=s.executeUpdate();
            }
            if(inserted==1) try(PreparedStatement s=db.prepareStatement("INSERT INTO ami_state VALUES (?,?,?,?) ON CONFLICT (meter_id) DO UPDATE SET transformer_id=EXCLUDED.transformer_id, measured_at=EXCLUDED.measured_at, event_code=EXCLUDED.event_code WHERE ami_state.measured_at <= EXCLUDED.measured_at")) {
                s.setString(1,d.meter());s.setString(2,d.transformer());s.setObject(3,d.timestamp());s.setString(4,d.event());s.executeUpdate();
            }
            db.commit();return inserted==1;
        } catch(SQLException e){try{db.rollback();}catch(SQLException rollback){e.addSuppressed(rollback);}throw e;}
    }
    public long count() throws SQLException {try(Statement s=db.createStatement();ResultSet r=s.executeQuery("SELECT count(*) FROM ami_reading")){r.next();long n=r.getLong(1);db.commit();return n;}catch(SQLException e){db.rollback();throw e;}}
    public java.util.List<DeviceState> latestStates() throws SQLException {
        java.util.List<DeviceState> out=new java.util.ArrayList<>();
        try(Statement s=db.createStatement();ResultSet r=s.executeQuery("SELECT meter_id, transformer_id, measured_at, event_code FROM ami_state")){
            while(r.next()) out.add(new DeviceState(r.getString(1),r.getString(2),r.getObject(3,java.time.LocalDateTime.class),r.getString(4)));
            db.commit();return out;
        }catch(SQLException e){db.rollback();throw e;}
    }
    public void close() throws SQLException {db.close();}
}
