package vysh;

import io.javalin.Javalin;
import io.javalin.http.BadRequestResponse;
import io.javalin.http.Context;
import io.javalin.http.HttpResponseException;
import io.javalin.json.JavalinJackson;
import org.jdbi.v3.core.JdbiException;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.Map;

public final class Http {
    public static Javalin server() {
        return Javalin.create(config -> {
            config.http.maxRequestSize = 16 * 1024;
            config.jsonMapper(new JavalinJackson(Json.MAPPER, false));
        }).exception(HttpResponseException.class, (e, ctx) ->
                ctx.status(e.getStatus()).json(Map.of("error", e.getMessage())))
          .exception(JdbiException.class, (e, ctx) -> {
              LoggerFactory.getLogger(Http.class).error("Ошибка БД", e);
              ctx.status(503).json(Map.of("error", "Операция с базой не выполнена"));
          });
    }

    public static String user(Context ctx) {
        String id = ctx.queryParam("user_id");
        if (!Messages.validUser(id))
            throw new BadRequestResponse("Нужен user_id из 1–64 символов A-Z, a-z, 0-9, _ или -");
        return id;
    }

    public static <T> T body(Context ctx, Class<T> type) {
        try {
            T value = Json.MAPPER.readValue(ctx.bodyAsBytes(), type);
            if (value != null) return value;
        } catch (IOException e) {
            throw new BadRequestResponse("Проверьте поля и типы данных в JSON");
        }
        throw new BadRequestResponse("Ожидается объект JSON");
    }

    public static long amount(long value) {
        if (value <= 0) throw new BadRequestResponse("Нужна положительная сумма в копейках");
        return value;
    }
}
