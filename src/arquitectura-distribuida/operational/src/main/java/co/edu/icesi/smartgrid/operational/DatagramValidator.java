package co.edu.icesi.smartgrid.operational;
import java.time.*; import java.time.format.*; import java.util.*;
public final class DatagramValidator {
 public static final Set<String> EVENTS=Set.of("NORMAL","VOLTAGE_SAG","TAMPER_ALARM","OVERLOAD","LAST_GASP");
 public static final DateTimeFormatter TS=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss").withResolverStyle(ResolverStyle.STRICT);
 public record Message(String id, String kind, String payload) {}
 public static Message validate(String id,String kind,String payload){
  if(id==null||!id.matches("[A-Za-z0-9._:-]{1,128}")) throw new IllegalArgumentException("message id");
  String[] f=payload.split(",",-1); for(String s:f) if(s.isBlank()||s.contains("\n")||s.contains("\r")||s.length()>256) throw new IllegalArgumentException("field");
  if("telemetry".equals(kind)) {if(f.length!=7||!EVENTS.contains(f[6]))throw new IllegalArgumentException("R12"); LocalDateTime.parse(f[2],TS); for(int i=3;i<=5;i++){double v=Double.parseDouble(f[i]);if(!Double.isFinite(v)||v<0)throw new IllegalArgumentException("number");}}
  else if("field".equals(kind)){if(f.length!=8)throw new IllegalArgumentException("field report");LocalDateTime.parse(f[1],TS);}
  else throw new IllegalArgumentException("kind"); return new Message(id,kind,payload);
 }
}