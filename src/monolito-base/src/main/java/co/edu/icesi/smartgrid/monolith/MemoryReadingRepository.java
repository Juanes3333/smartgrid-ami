package co.edu.icesi.smartgrid.monolith;
import java.util.HashMap;
import java.util.Map;
/** Only for local smoke tests: no durability. */
public final class MemoryReadingRepository implements ReadingRepository {
    private final Map<String,Datagram> rows=new HashMap<>();
    public boolean save(Datagram d){return rows.putIfAbsent(d.id(),d)==null;}
    public long count(){return rows.size();}
    public java.util.List<DeviceState> latestStates(){
        Map<String,Datagram> last=new HashMap<>();
        for(Datagram d:rows.values()) last.merge(d.meter(),d,(a,b)->a.timestamp().isAfter(b.timestamp())?a:b);
        return last.values().stream().map(d->new DeviceState(d.meter(),d.transformer(),d.timestamp(),d.event())).toList();
    }
    public void close(){rows.clear();}
}
