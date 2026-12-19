package vysh;

import com.rabbitmq.client.*;
import org.jdbi.v3.core.Jdbi;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

public final class Broker {
    private static final Logger LOG = LoggerFactory.getLogger(Broker.class);

    private static final AMQP.BasicProperties JSON = new AMQP.BasicProperties.Builder()
            .contentType("application/json").deliveryMode(2).build();

    public static <T extends Messages.Event> void start(Jdbi db, String outgoing, String incoming,
                                                       Class<T> type, Consumer<T> handler) {
        var factory = new ConnectionFactory();
        factory.setHost("rabbit");
        factory.setUsername("market");
        factory.setPassword("market");
        factory.setAutomaticRecoveryEnabled(false);

        Thread.ofPlatform().daemon().name("rabbit").start(() -> {
            while (true) {
                try (var connection = factory.newConnection();
                     var sender = connection.createChannel();
                     var receiver = connection.createChannel()) {
                    declare(sender, outgoing);
                    declare(receiver, incoming);
                    receiver.basicQos(16);
                    receiver.basicConsume(incoming, false,
                            (tag, delivery) -> receive(receiver, delivery, type, handler),
                            tag -> receiver.abort());
                    publish(db, outgoing, sender, receiver);
                } catch (Exception e) {
                    LOG.warn("Переподключение к RabbitMQ через 2 с: {}", e.toString());
                }
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
            }
        });
    }

    private static void declare(Channel channel, String queue) throws IOException {
        channel.queueDeclare(queue + ".invalid", true, false, false, null);
        channel.queueDeclare(queue, true, false, false, Map.of(
                "x-dead-letter-exchange", "", "x-dead-letter-routing-key", queue + ".invalid"));
    }

    private static void publish(Jdbi db, String queue, Channel sender, Channel receiver) throws Exception {
        sender.confirmSelect();
        var returned = new AtomicBoolean();
        sender.addReturnListener(message -> returned.set(true));
        while (sender.isOpen() && receiver.isOpen()) {
            var batch = Outbox.pending(db);
            if (batch.isEmpty()) {
                Thread.sleep(200);
                continue;
            }
            for (var entry : batch) {
                sender.basicPublish("", queue, true, JSON, entry.body());
            }
            sender.waitForConfirmsOrDie(5000);
            // RabbitMQ подтверждает и публикацию без маршрута, но сначала присылает basic.return.
            if (returned.get()) throw new IOException("Нет очереди " + queue);
            Outbox.remove(db, batch);
        }
    }

    private static <T> void receive(Channel channel, Delivery delivery, Class<T> type, Consumer<T> handler)
            throws IOException {
        long tag = delivery.getEnvelope().getDeliveryTag();
        T message;
        try {
            message = Json.MAPPER.readValue(delivery.getBody(), type);
            if (message == null) throw new IOException("Пустое сообщение");
        } catch (IOException e) {
            LOG.warn("Некорректное сообщение: {}", e.getMessage());
            channel.basicReject(tag, false);
            return;
        }
        try {
            handler.accept(message);
            channel.basicAck(tag, false);
        } catch (Exception e) {
            LOG.error("Ошибка обработки, повтор после переподключения", e);
            channel.abort();
        }
    }
}
