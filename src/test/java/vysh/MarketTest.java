package vysh;

import org.jdbi.v3.core.Jdbi;
import org.jdbi.v3.core.statement.UnableToExecuteStatementException;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import vysh.Messages.PaymentRequest;
import vysh.Messages.PaymentResult;
import vysh.orders.Orders;
import vysh.payments.Payments;

import java.io.IOException;
import java.util.ArrayList;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.*;
import static vysh.orders.Orders.Status.*;

@EnabledIfEnvironmentVariable(named = "DB_HOST", matches = "test-db")
class MarketTest {
    private static Jdbi db;
    private static Orders orders;
    private static Payments payments;

    @BeforeAll
    static void connect() throws IOException {
        db = Database.open("orders", "payments", "outbox");
        orders = new Orders(db);
        payments = new Payments(db);
    }

    @BeforeEach
    void reset() {
        db.useHandle(h -> h.execute("TRUNCATE accounts, orders, inbox, outbox"));
        assertTrue(payments.open("alice"));
    }

    @Test
    void orderBelongsToCustomerAndOnlyFirstResultCounts() throws Exception {
        var order = orders.create("alice", 50, "Блокнот");
        assertEquals(NEW, order.status());
        assertEquals(new PaymentRequest(order.id(), "alice", 50), onlyMessage(PaymentRequest.class));
        assertTrue(orders.list("bob").isEmpty());
        assertTrue(orders.find("bob", order.id()).isEmpty());
        orders.complete(new PaymentResult(order.id(), true));
        orders.complete(new PaymentResult(order.id(), false));
        assertEquals(FINISHED, orders.find("alice", order.id()).orElseThrow().status());
    }

    @Test
    void oneAccountAndNoOverflow() {
        assertFalse(payments.open("alice"));
        assertTrue(payments.topUp("bob", 1).isEmpty());
        assertThrows(IllegalArgumentException.class, () -> payments.topUp("alice", -1));
        payments.topUp("alice", Long.MAX_VALUE);
        assertTrue(payments.topUp("alice", 1).isEmpty());
        assertEquals(Long.MAX_VALUE, payments.balance("alice").orElseThrow());
    }

    @Test
    void concurrentDuplicatesDebitOnce() throws Exception {
        var request = new PaymentRequest(UUID.randomUUID(), "alice", 10);
        payments.topUp("alice", 1000);
        concurrently(32, () -> payments.pay(request));
        assertEquals(990L, payments.balance("alice").orElseThrow());
        assertEquals(new PaymentResult(request.orderId(), true), onlyMessage(PaymentResult.class));
    }

    @Test
    void onlyOneOrderCanSpendLastMoney() throws Exception {
        payments.topUp("alice", 10);
        concurrently(20, () -> payments.pay(new PaymentRequest(UUID.randomUUID(), "alice", 10)));
        int paid = 0;
        var results = Outbox.pending(db);
        assertEquals(20, results.size());
        for (var entry : results) {
            if (Json.MAPPER.readValue(entry.body(), PaymentResult.class).paid()) paid++;
        }
        assertEquals(1, paid);
        assertEquals(0L, payments.balance("alice").orElseThrow());
    }

    @Test
    void concurrentDepositsAndPaymentsDoNotLoseUpdates() throws Exception {
        payments.topUp("alice", 100);
        concurrently(32, () -> {
            payments.topUp("alice", 5);
            payments.pay(new PaymentRequest(UUID.randomUUID(), "alice", 3));
        });
        assertEquals(164L, payments.balance("alice").orElseThrow());
    }

    @Test
    void declinedPaymentCannotBeRetriedAfterOpeningAccount() throws Exception {
        var request = new PaymentRequest(UUID.randomUUID(), "bob", 10);
        payments.pay(request);
        assertEquals(new PaymentResult(request.orderId(), false), onlyMessage(PaymentResult.class));
        Outbox.remove(db, Outbox.pending(db));
        payments.open("bob");
        payments.topUp("bob", 10);
        payments.pay(request);
        assertEquals(10L, payments.balance("bob").orElseThrow());
        assertTrue(Outbox.pending(db).isEmpty());
    }

    @Test
    void outboxFailureRollsBackOrderInboxAndDebit() throws Exception {
        var request = new PaymentRequest(UUID.randomUUID(), "alice", 10);
        payments.topUp("alice", 10);
        db.useHandle(h -> h.execute("ALTER TABLE outbox ADD CONSTRAINT fail_write CHECK (false)"));
        try {
            assertThrows(UnableToExecuteStatementException.class, () -> orders.create("alice", 10, "Ручка"));
            assertThrows(UnableToExecuteStatementException.class, () -> payments.pay(request));
        } finally {
            db.useHandle(h -> h.execute("ALTER TABLE outbox DROP CONSTRAINT fail_write"));
        }
        assertTrue(orders.list("alice").isEmpty());
        assertEquals(10L, payments.balance("alice").orElseThrow());
        payments.pay(request);
        assertEquals(new PaymentResult(request.orderId(), true), onlyMessage(PaymentResult.class));
    }

    private <T> T onlyMessage(Class<T> type) throws IOException {
        var pending = Outbox.pending(db);
        assertEquals(1, pending.size());
        return Json.MAPPER.readValue(pending.getFirst().body(), type);
    }

    private void concurrently(int count, Runnable task) throws Exception {
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var results = new ArrayList<Future<?>>();
            for (int i = 0; i < count; i++) results.add(pool.submit(task));
            for (var result : results) result.get();
        }
    }
}
