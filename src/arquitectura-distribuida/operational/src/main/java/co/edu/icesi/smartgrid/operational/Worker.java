package co.edu.icesi.smartgrid.operational;

import com.rabbitmq.client.Channel;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Worker operativo (Competing Consumers, P10): consume su cola y entrega cada mensaje a
 * {@code OperationalPersistenceService} por HTTP; ACK solo cuando la persistencia confirmó el efecto, NACK sin
 * reencolar (→ DeadLetterQueue) si el mensaje es inválido o la persistencia no responde tras varios intentos.
 *
 * <p>Procesa hasta {@code AMI_WORKER_CONCURRENCY} mensajes a la vez (prefetch del mismo tamaño). Antes procesaba uno
 * a la vez (prefetch 1) y cada mensaje esperaba la llamada HTTP y el commit en disco del anterior: ~7 mensajes/s por
 * worker en 205m05. El orden entre mensajes no se garantiza; el estado de la red ya lo tolera porque solo se
 * actualiza con lecturas más recientes ({@code grid_state.measured_at}), y la idempotencia es por id de mensaje.
 */
final class Worker {

    static void run(String queue) throws Exception {
        int concurrency = Integer.parseInt(Broker.env("AMI_WORKER_CONCURRENCY", "16"));
        var conn = Broker.connect();
        Channel ch = conn.createChannel();
        Broker.declare(ch);
        ch.basicQos(concurrency);
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(3)).build();
        URI uri = URI.create(Broker.env("AMI_PERSIST_URL", "http://localhost:8080/persist"));
        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        ch.basicConsume(queue, false, (tag, d) -> pool.execute(() -> {
            long n = d.getEnvelope().getDeliveryTag();
            boolean ok = false;
            for (int attempt = 0; attempt < 5; attempt++) {
                try {
                    var req = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10))
                            .header("X-Message-Id", d.getProperties().getMessageId())
                            .header("X-Message-Kind", d.getProperties().getType())
                            .POST(HttpRequest.BodyPublishers.ofByteArray(d.getBody())).build();
                    int status = client.send(req, HttpResponse.BodyHandlers.discarding()).statusCode();
                    if (status == 200) {
                        ok = true;
                        break;
                    }
                    if (status >= 400 && status < 500) break; // inválido o id reutilizado: no reintentar
                } catch (Exception e) {
                    System.err.println("[" + queue + "] " + e);
                }
                try {
                    Thread.sleep(1000L * (attempt + 1));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
            try {
                // Los ACK/NACK de un canal se serializan: el canal no debe usarse a la vez desde varios hilos.
                synchronized (ch) {
                    if (ok) ch.basicAck(n, false);
                    else ch.basicNack(n, false, false);
                }
            } catch (Exception e) {
                System.err.println("[" + queue + "] ack falló: " + e);
            }
        }), tag -> { });
        System.out.println("[" + queue + "] consumiendo con " + concurrency + " mensajes en paralelo");
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            pool.shutdown();
            try {
                conn.close();
            } catch (Exception ignored) {
            }
        }));
        new CountDownLatch(1).await();
    }
}
