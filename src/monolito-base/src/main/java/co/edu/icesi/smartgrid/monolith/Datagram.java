package co.edu.icesi.smartgrid.monolith;
import java.time.LocalDateTime;
import java.time.format.*;
import java.util.Set;
public record Datagram(String id,String meter,String transformer,LocalDateTime timestamp,double voltage,double power,double energy,String event) {
    private static final Set<String> EVENTS=Set.of("NORMAL","VOLTAGE_SAG","TAMPER_ALARM","OVERLOAD","LAST_GASP");
    private static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);
    public static Datagram parse(String id,String row) {
        String[] f=row.strip().split(",",-1);
        if(id==null||id.isBlank()||id.length()>128||f.length!=7||f[0].isBlank()||f[1].isBlank()||!EVENTS.contains(f[6])) throw new IllegalArgumentException("invalid datagram");
        double v=Double.parseDouble(f[3]),p=Double.parseDouble(f[4]),e=Double.parseDouble(f[5]);
        if(!Double.isFinite(v)||!Double.isFinite(p)||!Double.isFinite(e)||v<0||p<0||e<0) throw new IllegalArgumentException("invalid measurement");
        return new Datagram(id,f[0],f[1],LocalDateTime.parse(f[2],FORMAT),v,p,e,f[6]);
    }
}
