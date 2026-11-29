package co.edu.icesi.smartgrid.monolith;
import java.util.HashMap;
import java.util.Map;
/** Only for local smoke tests: no durability. */
public final class MemoryReadingRepository implements ReadingRepository {
    private final Map<String,Datagram> rows=new HashMap<>();
    public boolean save(Datagram d){return rows.putIfAbsent(d.id(),d)==null;}
    public long count(){return rows.size();}
    public void close(){rows.clear();}
}
