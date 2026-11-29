package co.edu.icesi.smartgrid.distributed.analytics;

import co.edu.icesi.smartgrid.distributed.BrokerTopology;
import com.rabbitmq.client.AMQP;
import com.rabbitmq.client.Channel;
import com.rabbitmq.client.Connection;
import com.rabbitmq.client.ConnectionFactory;
import com.rabbitmq.client.MessageProperties;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeoutException;

/**
 * Conexión y declaración de la parte analítica de la topología de {@code config/rabbitmq-definitions.json}.
 * Las declaraciones usan los mismos argumentos que ese archivo, así que son idempotentes si ya se importó.
 * Credenciales solo por variables de entorno ({@code AMI_RABBIT_*}); nunca en archivos.
 */
public final class AmqpSupport {

    private AmqpSupport() {
    }

    public static Connection connect(String clientName) throws IOException, TimeoutException {
        ConnectionFactory f = new ConnectionFactory();
        f.setHost(env("AMI_RABBIT_HOST", "localhost"));
        f.setPort(Integer.parseInt(env("AMI_RABBIT_PORT", "5672")));
        f.setVirtualHost(env("AMI_RABBIT_VHOST", "/"));
        f.setUsername(required("AMI_RABBIT_USER"));
        f.setPassword(required("AMI_RABBIT_PASSWORD"));
        f.setAutomaticRecoveryEnabled(true);
        return f.newConnection(clientName);
    }

    public static String brokerLabel() {
        return env("AMI_RABBIT_HOST", "localhost") + ":" + env("AMI_RABBIT_PORT", "5672") + env("AMI_RABBIT_VHOST", "/");
    }

    /** Exchange, colas de tareas y resultados con su DLQ, y sus bindings. */
    public static void declareAnalytics(Channel ch) throws IOException {
        ch.exchangeDeclare(BrokerTopology.EXCHANGE, "direct", true, false, false, Map.of());
        Map<String, Object> dlx = Map.of("x-dead-letter-exchange", BrokerTopology.EXCHANGE,
                "x-dead-letter-routing-key", BrokerTopology.DEAD_KEY);
        ch.queueDeclare(BrokerTopology.TASK, true, false, false, dlx);
        ch.queueDeclare(BrokerTopology.RESULT, true, false, false, dlx);
        ch.queueDeclare(BrokerTopology.DEAD, true, false, false, Map.of());
        ch.queueBind(BrokerTopology.TASK, BrokerTopology.EXCHANGE, BrokerTopology.TASK_KEY);
        ch.queueBind(BrokerTopology.RESULT, BrokerTopology.EXCHANGE, BrokerTopology.RESULT_KEY);
        ch.queueBind(BrokerTopology.DEAD, BrokerTopology.EXCHANGE, BrokerTopology.DEAD_KEY);
    }

    /** Publica persistente (deliveryMode=2), mandatory, y espera la confirmación del broker. */
    public static void publishConfirmed(Channel ch, String routingKey, String messageId, byte[] body)
            throws IOException, InterruptedException, TimeoutException {
        AMQP.BasicProperties props = MessageProperties.PERSISTENT_BASIC.builder()
                .contentType("application/json").messageId(messageId).build();
        ch.basicPublish(BrokerTopology.EXCHANGE, routingKey, true, props, body);
        ch.waitForConfirmsOrDie(30_000);
    }

    private static String env(String name, String def) {
        String v = System.getenv(name);
        return v == null || v.isBlank() ? def : v;
    }

    private static String required(String name) {
        String v = System.getenv(name);
        if (v == null || v.isBlank()) throw new IllegalStateException("Configura la variable de entorno " + name);
        return v;
    }
}
