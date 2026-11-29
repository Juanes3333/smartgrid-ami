package co.edu.icesi.smartgrid.operational;
import com.rabbitmq.client.*; import java.nio.charset.StandardCharsets; import java.util.concurrent.atomic.AtomicBoolean;
public final class EventPublisher implements AutoCloseable {
 private final Connection conn; private final Channel channel; private final AtomicBoolean returned=new AtomicBoolean();
 public EventPublisher()throws Exception{conn=Broker.connect();channel=conn.createChannel();Broker.declare(channel);channel.confirmSelect();channel.addReturnListener(r->returned.set(true));}
 public synchronized void publish(DatagramValidator.Message m)throws Exception{returned.set(false);var props=new AMQP.BasicProperties.Builder().deliveryMode(2).contentType("text/csv").messageId(m.id()).type(m.kind()).build();channel.basicPublish("AMIExchange",MessageRouter.key(m),true,props,m.payload().getBytes(StandardCharsets.UTF_8));channel.waitForConfirmsOrDie(10000);if(returned.get())throw new IllegalStateException("unroutable");}
 public void close()throws Exception{conn.close();}
}