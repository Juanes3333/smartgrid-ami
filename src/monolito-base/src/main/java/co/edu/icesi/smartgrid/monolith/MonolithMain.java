package co.edu.icesi.smartgrid.monolith;
import com.sun.net.httpserver.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.DateTimeException;
import java.util.Objects;
import java.util.concurrent.Executors;
public final class MonolithMain {
    public static void main(String[] args) throws Exception {
        if(args.length==2&&args[0].equals("r7")){
            var result=new R7Integration().run(Path.of(args[1]));
            System.out.println("R7: "+result.transformerMonthly().size()+" balances por transformador");return;
        }
        boolean memory=args.length==1&&args[0].equals("memory");
        if(args.length!=0&&!memory)throw new IllegalArgumentException("Uso: [memory] o r7 <config>");
        ReadingRepository repo=memory?new MemoryReadingRepository():new JdbcReadingRepository(System.getenv().getOrDefault("AMI_DB_URL","jdbc:postgresql://localhost:5432/smartgrid"),System.getenv().getOrDefault("AMI_DB_USER","smartgrid"),Objects.requireNonNull(System.getenv("AMI_DB_PASSWORD"),"Configura AMI_DB_PASSWORD"));
        // Consola del COD (MVC + Observer) en el mismo proceso; se omite si no hay AMI_TOPOLOGY_DIR.
        var cod=co.edu.icesi.smartgrid.monolith.cod.CODRuntime.startFromEnv(repo,memory);
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",Integer.parseInt(System.getenv().getOrDefault("AMI_HTTP_PORT","8080"))),0);
        var executor=Executors.newSingleThreadExecutor();server.setExecutor(executor);
        server.createContext("/telemetry",x->{try{
            if(!x.getRequestMethod().equals("POST")){reply(x,405,"POST required");return;}
            byte[] bytes=x.getRequestBody().readNBytes(4097);
            if(bytes.length>4096){reply(x,413,"too large");return;}
            var d=Datagram.parse(x.getRequestHeaders().getFirst("X-Message-Id"),new String(bytes,StandardCharsets.UTF_8));
            boolean inserted=repo.save(d);
            if(inserted&&cod!=null)cod.onPersisted(d); // actualiza el estado de la red en la consola, en el mismo hilo síncrono
            reply(x,200,inserted?(memory?"stored in memory":"persisted"):"duplicate");
        }catch(IllegalArgumentException|DateTimeException e){reply(x,400,"invalid datagram");}catch(SQLException e){reply(x,503,"persistence unavailable");}finally{x.close();}});
        server.createContext("/health",x->{try{reply(x,200,memory?"memory - non durable":"jdbc configured");}finally{x.close();}});
        server.createContext("/metrics",x->{try{if(!x.getRequestMethod().equals("GET")){reply(x,405,"GET required");return;}reply(x,200,"unique_readings="+repo.count());}catch(SQLException e){reply(x,503,"persistence unavailable");}finally{x.close();}});
        Runtime.getRuntime().addShutdownHook(new Thread(()->{server.stop(1);executor.shutdown();if(cod!=null)cod.close();try{repo.close();}catch(SQLException e){System.err.println(e.getMessage());}}));
        server.start();System.out.println("Monolith: http://127.0.0.1:"+server.getAddress().getPort()+"/telemetry; mode="+(memory?"memory":"jdbc"));
    }
    private static void reply(HttpExchange x,int status,String body)throws java.io.IOException{byte[] b=body.getBytes(StandardCharsets.UTF_8);x.sendResponseHeaders(status,b.length);x.getResponseBody().write(b);}
}
