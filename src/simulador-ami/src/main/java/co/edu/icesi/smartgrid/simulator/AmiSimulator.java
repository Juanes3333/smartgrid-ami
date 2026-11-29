package co.edu.icesi.smartgrid.simulator;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
public final class AmiSimulator {
    private static final DateTimeFormatter FORMAT=DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm:ss");
    private static final String[] EVENTS={"VOLTAGE_SAG","TAMPER_ALARM","OVERLOAD","LAST_GASP"};
    private record Reading(String id,String row) {}
    public static void main(String[] args) throws Exception {
        String endpoint=args.length>0?args[0]:"stdout";
        int rounds=args.length>1?Integer.parseInt(args[1]):1;
        int period=args.length>2?Integer.parseInt(args[2]):30;
        if(rounds<1 || period<1) throw new IllegalArgumentException("rounds y period deben ser positivos");
        boolean alarms=args.length>3 && args[3].equals("alarms");
        double[] energy=new double[720]; Random rng=new Random(42);
        ExecutorService pool=Executors.newFixedThreadPool(16);
        HttpClient http=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        AtomicInteger ok=new AtomicInteger(), failed=new AtomicInteger();
        try {
            for(int round=0;round<rounds;round++) {
                long start=System.nanoTime();
                String ts=LocalDateTime.now(ZoneOffset.UTC).format(FORMAT);
                List<Reading> readings=new ArrayList<>();
                for(int t=0;t<80;t++) {
                    String tr="T-"+((t/20+1)*100+t%20+1); double total=0;
                    for(int m=0;m<8;m++) {
                        int i=t*8+m; double p=0.5+rng.nextDouble()*4; double v=120+rng.nextDouble()*4-2;
                        String event=alarms && round==0 && i<4?EVENTS[i]:"NORMAL";
                        if(event.equals("VOLTAGE_SAG")) v=99;
                        if(event.equals("OVERLOAD")) p=12;
                        if(event.equals("LAST_GASP")) {v=0;p=0;}
                        total+=p; if(event.equals("TAMPER_ALARM")) p*=0.5;
                        energy[i]+=p*period/3600.0;
                        readings.add(make(String.format(Locale.ROOT,"SM-%04d",i+1),tr,ts,v,p,energy[i],event));
                    }
                    double p=total*1.03; energy[640+t]+=p*period/3600.0;
                    readings.add(make("MACRO-"+tr,tr,ts,120,p,energy[640+t],"NORMAL"));
                }
                List<Callable<Void>> jobs=new ArrayList<>();
                for(Reading r:readings) jobs.add(()->{try {
                    if(endpoint.equals("stdout")) {System.out.println(r.row());ok.incrementAndGet();}
                    else {var req=HttpRequest.newBuilder(URI.create(endpoint)).timeout(Duration.ofSeconds(10)).header("Content-Type","text/csv").header("X-Message-Id",r.id()).POST(HttpRequest.BodyPublishers.ofString(r.row())).build(); int status=http.send(req,HttpResponse.BodyHandlers.discarding()).statusCode(); if(status>=200&&status<300)ok.incrementAndGet();else failed.incrementAndGet();}
                }catch(Exception ex){failed.incrementAndGet();}return null;});
                pool.invokeAll(jobs);
                if(round+1<rounds) {long sleep=period*1000L-TimeUnit.NANOSECONDS.toMillis(System.nanoTime()-start); if(sleep>0)Thread.sleep(sleep);}
            }
        }finally{pool.shutdown();}
        System.err.printf("HTTP aceptados o impresos: %d; fallidos: %d%n",ok.get(),failed.get());
    }
    private static Reading make(String meter,String transformer,String ts,double v,double p,double e,String event){return new Reading(UUID.randomUUID().toString(),String.format(Locale.ROOT,"%s,%s,%s,%.1f,%.3f,%.2f,%s",meter,transformer,ts,v,p,e,event));}
}
