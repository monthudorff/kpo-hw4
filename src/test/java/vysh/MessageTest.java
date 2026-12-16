package vysh;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vysh.Messages.PaymentRequest;

import java.io.IOException;

import static org.junit.jupiter.api.Assertions.assertThrows;

class MessageTest {
    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.5", "\"10\"", "null", "9223372036854775808", "1,\"amount\":2"})
    void rejectsInvalidAmounts(String amount) {
        String body = """
                {"order_id":"c22a7c33-2181-447c-bec3-1143b0f39585","user_id":"alice","amount":%s}
                """.formatted(amount);
        assertThrows(IOException.class, () -> Json.MAPPER.readValue(body, PaymentRequest.class));
    }
}
