package vysh.orders;

import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.mapper.reflect.ConstructorMapper;
import vysh.Messages.PaymentRequest;
import vysh.Messages.PaymentResult;
import vysh.Outbox;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public final class Orders {
    public enum Status { NEW, FINISHED, CANCELLED }

    public record Order(UUID id, String userId, long amount, String description, Status status) {}

    private final Jdbi db;

    public Orders(Jdbi db) {
        this.db = db;
        db.registerRowMapper(ConstructorMapper.factory(Order.class));
    }

    public Order create(String userId, long amount, String description) {
        var order = new Order(UUID.randomUUID(), userId, amount, description, Status.NEW);
        db.useTransaction(tx -> {
            tx.execute("INSERT INTO orders(id, user_id, amount, description) VALUES (?, ?, ?, ?)",
                    order.id(), userId, amount, description);
            Outbox.add(tx, new PaymentRequest(order.id(), userId, amount));
        });
        return order;
    }

    public List<Order> list(String userId) {
        return db.withHandle(h -> h.select("SELECT * FROM orders WHERE user_id = ? ORDER BY created_at DESC", userId)
                .mapTo(Order.class).list());
    }

    public Optional<Order> find(String userId, UUID id) {
        return db.withHandle(h -> h.select("SELECT * FROM orders WHERE user_id = ? AND id = ?", userId, id)
                .mapTo(Order.class).findOne());
    }

    public void complete(PaymentResult result) {
        Status status = result.paid() ? Status.FINISHED : Status.CANCELLED;
        db.useHandle(h -> h.execute("UPDATE orders SET status = ? WHERE id = ? AND status = 'NEW'",
                status.name(), result.orderId()));
    }
}
