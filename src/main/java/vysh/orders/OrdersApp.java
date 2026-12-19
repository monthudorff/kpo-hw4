package vysh.orders;

import io.javalin.http.BadRequestResponse;
import io.javalin.http.NotFoundResponse;
import vysh.Broker;
import vysh.Database;
import vysh.Http;

import java.util.UUID;

import static vysh.Messages.*;

public final class OrdersApp {
    private record NewOrder(long amount, String description) {}

    public static void main(String[] args) throws Exception {
        var db = Database.open("orders", "outbox");
        var orders = new Orders(db);
        Broker.start(db, REQUESTS, RESULTS, PaymentResult.class, orders::complete);

        Http.server()
                .post("/orders", ctx -> {
                    var request = Http.body(ctx, NewOrder.class);
                    String text = request.description().strip();
                    if (text.isEmpty() || text.length() > 500 || text.indexOf(0) >= 0)
                        throw new BadRequestResponse("Описание должно содержать от 1 до 500 символов");
                    var order = orders.create(Http.user(ctx), Http.amount(request.amount()), text);
                    ctx.status(201).json(order);
                })
                .get("/orders", ctx -> ctx.json(orders.list(Http.user(ctx))))
                .get("/orders/{id}", ctx -> {
                    UUID id;
                    try {
                        id = UUID.fromString(ctx.pathParam("id"));
                    } catch (IllegalArgumentException e) {
                        throw new BadRequestResponse("Некорректный UUID заказа");
                    }
                    ctx.json(orders.find(Http.user(ctx), id)
                            .orElseThrow(() -> new NotFoundResponse("Заказ не найден")));
                })
                .start(8080);
    }
}
