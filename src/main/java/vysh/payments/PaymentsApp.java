package vysh.payments;

import io.javalin.http.ConflictResponse;
import io.javalin.http.NotFoundResponse;
import vysh.Broker;
import vysh.Database;
import vysh.Http;

import static vysh.Messages.*;

public final class PaymentsApp {
    private record TopUp(long amount) {}
    private record Account(String userId, long balance) {}

    public static void main(String[] args) throws Exception {
        var db = Database.open("payments", "outbox");
        var payments = new Payments(db);
        Broker.start(db, RESULTS, REQUESTS, PaymentRequest.class, payments::pay);

        Http.server()
                .post("/accounts", ctx -> {
                    String user = Http.user(ctx);
                    if (!payments.open(user)) throw new ConflictResponse("Счёт уже открыт");
                    ctx.status(201).json(new Account(user, 0));
                })
                .post("/accounts/top-up", ctx -> {
                    String user = Http.user(ctx);
                    long amount = Http.amount(Http.body(ctx, TopUp.class).amount());
                    long balance = payments.topUp(user, amount).orElseThrow(() ->
                            payments.balance(user).isPresent() ? new ConflictResponse("Превышен лимит счёта")
                                    : new NotFoundResponse("Счёт не найден"));
                    ctx.json(new Account(user, balance));
                })
                .get("/accounts/balance", ctx -> {
                    String user = Http.user(ctx);
                    long balance = payments.balance(user).orElseThrow(() -> new NotFoundResponse("Счёт не найден"));
                    ctx.json(new Account(user, balance));
                })
                .start(8080);
    }
}
