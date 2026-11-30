package co.edu.icesi.smartgrid.operational;

import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * {@code EventPublisher} (Reliable Messaging): publica cada mensaje validado en {@code AMIExchange}, persistente
 * (deliveryMode=2) y {@code mandatory}, y solo responde cuando el broker lo confirma (publisher confirms).
 *
 * <p>Cada hilo del gateway usa su propio canal (los canales de RabbitMQ no deben compartirse entre hilos). Antes había
 * un único canal {@code synchronized}: los 16 hilos hacían fila y cada mensaje esperaba la escritura en disco del
 * anterior; con el disco cargado, los envíos del simulador expiraban. Con un canal por hilo, las confirmaciones
 * ocurren en paralelo y RabbitMQ agrupa las escrituras.
 */
public final class EventPublisher implements AutoCloseable {

    private record PublishChannel(Channel channel, AtomicBoolean returned) {
    }

    private final Connection conn;
    private final List<PublishChannel> all = new CopyOnWriteArrayList<>();
    private final ThreadLocal<PublishChannel> local = new ThreadLocal<>();

    public EventPublisher() throws Exception {
        conn = Broker.connect();
        try (Channel ch = conn.createChannel()) {
            Broker.declare(ch);
        }
    }

    private PublishChannel channel() throws Exception {
        PublishChannel pc = local.get();
        if (pc != null && pc.channel().isOpen()) return pc;
        Channel ch = conn.createChannel();
        ch.confirmSelect();
        AtomicBoolean returned = new AtomicBoolean();
        ch.addReturnListener(r -> returned.set(true));
        pc = new PublishChannel(ch, returned);
        local.set(pc);
        all.add(pc);
        return pc;
    }

    public void publish(DatagramValidator.Message m) throws Exception {
        PublishChannel pc = channel();
        pc.returned().set(false);
        var props = new AMQP.BasicProperties.Builder().deliveryMode(2).contentType("text/csv").messageId(m.id())
                .type(m.kind()).build();
        pc.channel().basicPublish("AMIExchange", MessageRouter.key(m), true, props,
                m.payload().getBytes(StandardCharsets.UTF_8));
        pc.channel().waitForConfirmsOrDie(10_000);
        if (pc.returned().get()) throw new IllegalStateException("unroutable");
    }

    @Override
    public void close() throws Exception {
        conn.close();
    }
}
