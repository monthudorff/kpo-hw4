package vysh;

import java.util.UUID;

public final class Messages {
    public static final String REQUESTS = "payment.requests";
    public static final String RESULTS = "payment.results";

    static boolean validUser(String id) {
        return id != null && id.matches("[A-Za-z0-9_-]{1,64}");
    }

    public sealed interface Event {}

    public record PaymentRequest(UUID orderId, String userId, long amount) implements Event {
        public PaymentRequest {
            if (!validUser(userId) || amount <= 0) throw new IllegalArgumentException("Некорректный платёж");
        }
    }

    public record PaymentResult(UUID orderId, boolean paid) implements Event {}
}
