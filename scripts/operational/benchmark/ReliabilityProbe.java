package co.edu.icesi.smartgrid.simulator;
import java.nio.file.Path;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
/** Uses the actual simulator journal and sender, with exactly 100 deterministic IDs. */
public final class ReliabilityProbe {
 public static void main(String[] args)throws Exception {
  String mode=args[0], endpoint=args[1], prefix=args[3]; Path journal=Path.of(args[2]);
  if(mode.equals("prepare")) {
   String ts=LocalDateTime.now(ZoneOffset.UTC).format(DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss"));
   try(var store=new PendingMessageStore(journal)) {
    if(!store.snapshot().isEmpty())throw new IllegalStateException("journal not empty");
    for(int i=0;i<100;i++){int t=i/8;String tr="T-"+((t/20+1)*100+t%20+1);String row=String.format(Locale.ROOT,"SM-%04d,%s,%s,0.0,0.000,10.00,LAST_GASP",i+1,tr,ts);store.add(prefix+i,row);}
   }
  } else if(mode.equals("flush")) {try(var sender=new TelemetrySender(endpoint,journal)){sender.flush();}}
  else throw new IllegalArgumentException("prepare|flush");
 }
}
