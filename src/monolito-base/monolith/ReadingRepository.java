package co.edu.icesi.smartgrid.monolith;
import java.sql.SQLException;
public interface ReadingRepository extends AutoCloseable {
    boolean save(Datagram reading) throws SQLException;
    long count() throws SQLException;
    void close() throws SQLException;
}
