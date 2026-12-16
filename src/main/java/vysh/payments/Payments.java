package vysh.payments;

import org.jdbi.v3.core.Jdbi;
import vysh.Messages.PaymentRequest;
import vysh.Messages.PaymentResult;
import vysh.Outbox;

import java.util.Optional;

public final class Payments {
    private final Jdbi db;

    public Payments(Jdbi db) {
        this.db = db;
    }

    public boolean open(String userId) {
        return db.withHandle(h -> h.execute(
                "INSERT INTO accounts(user_id) VALUES (?) ON CONFLICT DO NOTHING", userId) == 1);
    }

    public Optional<Long> balance(String userId) {
        return db.withHandle(h -> h.select("SELECT balance FROM accounts WHERE user_id = ?", userId)
                .mapTo(Long.class).findOne());
    }

    public Optional<Long> topUp(String userId, long amount) {
        if (amount <= 0) throw new IllegalArgumentException("Пополнение должно быть положительным");
        return db.withHandle(h -> h.select("""
                UPDATE accounts SET balance = balance + ?
                WHERE user_id = ? AND balance <= ?
                RETURNING balance
                """, amount, userId, Long.MAX_VALUE - amount).mapTo(Long.class).findOne());
    }

    public void pay(PaymentRequest request) {
        db.useTransaction(tx -> {
            int inserted = tx.execute("""
                    INSERT INTO inbox(order_id, user_id, amount) VALUES (?, ?, ?)
                    ON CONFLICT (order_id) DO NOTHING
                    """, request.orderId(), request.userId(), request.amount());
            if (inserted == 0) return;

            int debited = tx.execute("""
                    UPDATE accounts SET balance = balance - ?
                    WHERE user_id = ? AND balance >= ?
                    """, request.amount(), request.userId(), request.amount());
            Outbox.add(tx, new PaymentResult(request.orderId(), debited == 1));
        });
    }
}
