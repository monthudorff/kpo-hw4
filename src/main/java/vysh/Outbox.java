package vysh;

import com.fasterxml.jackson.core.JsonProcessingException;
import org.jdbi.v3.core.Handle;
import org.jdbi.v3.core.Jdbi;

import java.io.UncheckedIOException;
import java.util.List;

public final class Outbox {
    record Entry(long id, byte[] body) {}

    public static void add(Handle tx, Messages.Event event) {
        try {
            tx.execute("INSERT INTO outbox(body) VALUES (?)", Json.MAPPER.writeValueAsBytes(event));
        } catch (JsonProcessingException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<Entry> pending(Jdbi db) {
        return db.withHandle(h -> h.createQuery("SELECT id, body FROM outbox ORDER BY id LIMIT 64")
                .map((row, ctx) -> new Entry(row.getLong("id"), row.getBytes("body"))).list());
    }

    static void remove(Jdbi db, List<Entry> batch) {
        db.useHandle(h -> h.createUpdate("DELETE FROM outbox WHERE id IN (<ids>)")
                .bindList("ids", batch.stream().map(Entry::id).toList()).execute());
    }
}
