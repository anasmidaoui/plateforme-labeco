package ma.labeco.identity.infrastructure;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.identity.api.dto.ContactDtos.ContactMessage;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Messages de contact recus par le site. */
@Repository
public class ContactRepository {

    private static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");
    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcClient db;

    public ContactRepository(JdbcClient db) {
        this.db = db;
    }

    /** Message a enregistrer, champs deja nettoyes. */
    public record NewMessage(String subject, String name, String email, String phone, String company,
                             String orderReference, String message) {
    }

    public long insert(NewMessage m) {
        Map<String, Object> params = new HashMap<>();
        params.put("subject", m.subject());
        params.put("name", m.name());
        params.put("email", m.email());
        params.put("phone", m.phone());
        params.put("company", m.company());
        params.put("orderRef", m.orderReference());
        params.put("message", m.message());
        return db.sql("""
                        INSERT INTO contact_message (subject, name, email, phone, company, order_reference, message)
                        VALUES (:subject, :name, :email, :phone, :company, :orderRef, :message)
                        RETURNING id
                        """)
                .params(params)
                .query(Long.class)
                .single();
    }

    /** Messages envoyes par cette adresse depuis l'instant donne. */
    public int countSince(String email, Instant since) {
        return db.sql("""
                        SELECT count(*) FROM contact_message
                        WHERE lower(email) = lower(:email) AND created_at >= :since
                        """)
                .param("email", email)
                .param("since", OffsetDateTime.ofInstant(since, MOROCCO))
                .query(Integer.class)
                .single();
    }

    private static final String COLUMNS = """
            SELECT id, subject, name, email, phone, company, order_reference, message,
                   created_at, handled_at, handled_note
            FROM contact_message
            """;

    public Optional<ContactMessage> findById(long id) {
        return db.sql(COLUMNS + " WHERE id = :id").param("id", id).query(this::map).optional();
    }

    /** Les messages a traiter d'abord, puis les plus recents. */
    public List<ContactMessage> latest(int limit) {
        return db.sql(COLUMNS + " ORDER BY (handled_at IS NULL) DESC, created_at DESC LIMIT :limit")
                .param("limit", limit)
                .query(this::map)
                .list();
    }

    /** @return false si le message n'existe pas */
    public boolean markHandled(long id, String note) {
        return db.sql("""
                        UPDATE contact_message
                        SET handled_at = COALESCE(handled_at, now()), handled_note = CAST(:note AS text)
                        WHERE id = :id
                        """)
                .param("id", id)
                .param("note", note)
                .update() == 1;
    }

    /** « MSG-2026-00042 » : annee de reception puis numero du message. */
    public static String reference(long id, OffsetDateTime receivedAt) {
        return "MSG-%d-%05d".formatted(receivedAt.atZoneSameInstant(MOROCCO).getYear(), id);
    }

    private ContactMessage map(java.sql.ResultSet rs, int row) throws java.sql.SQLException {
        long id = rs.getLong("id");
        OffsetDateTime created = rs.getObject("created_at", OffsetDateTime.class);
        OffsetDateTime handled = rs.getObject("handled_at", OffsetDateTime.class);
        return new ContactMessage(
                String.valueOf(id),
                reference(id, created),
                rs.getString("subject"),
                rs.getString("name"),
                rs.getString("email"),
                rs.getString("phone"),
                rs.getString("company"),
                rs.getString("order_reference"),
                rs.getString("message"),
                created.atZoneSameInstant(MOROCCO).format(SHOWN),
                handled == null ? null : handled.atZoneSameInstant(MOROCCO).format(SHOWN),
                rs.getString("handled_note"));
    }
}
