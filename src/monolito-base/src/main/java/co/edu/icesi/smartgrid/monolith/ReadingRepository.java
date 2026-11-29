package co.edu.icesi.smartgrid.monolith;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;
public interface ReadingRepository extends AutoCloseable {
    /** Último estado persistido de un medidor (tabla ami_state); lo usa la consola del COD al arrancar. */
    record DeviceState(String meterId, String transformerId, LocalDateTime measuredAt, String eventCode) {}
    boolean save(Datagram reading) throws SQLException;
    long count() throws SQLException;
    List<DeviceState> latestStates() throws SQLException;
    void close() throws SQLException;
}
