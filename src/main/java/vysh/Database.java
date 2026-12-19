package vysh;

import com.zaxxer.hikari.HikariDataSource;
import org.jdbi.v3.core.Jdbi;

import java.io.IOException;

import static java.nio.charset.StandardCharsets.UTF_8;

public final class Database {
    public static Jdbi open(String... schemas) throws IOException {
        var pool = new HikariDataSource();
        pool.setJdbcUrl("jdbc:postgresql://" + System.getenv("DB_HOST") + "/market");
        pool.setUsername("market");
        pool.setPassword("market");
        pool.setConnectionTimeout(3000);
        var db = Jdbi.create(pool);
        for (String name : schemas) {
            try (var file = Database.class.getResourceAsStream("/" + name + ".sql")) {
                String sql = new String(file.readAllBytes(), UTF_8);
                db.useHandle(h -> h.createScript(sql).execute());
            }
        }
        return db;
    }
}
