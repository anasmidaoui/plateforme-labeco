package ma.labeco.quote.infrastructure;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteLineRequest;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteLineView;
import ma.labeco.quote.api.dto.QuoteDtos.QuoteView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Devis en SQL direct, comme les autres services : l'enum quote_status s'ecrit avec un cast. */
@Repository
public class QuoteRepository {

    private static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");

    private final JdbcClient db;

    public QuoteRepository(JdbcClient db) {
        this.db = db;
    }

    /** Demande a enregistrer, champs deja nettoyes. organizationId null pour un visiteur. */
    public record NewQuote(String reference, Long organizationId, String company, String ice, String contactName,
                           String email, String phone, String laboratoryType, String deliveryCity, LocalDate deadline,
                           String budget, String comment, boolean needsTechnicalVisit, List<QuoteLineRequest> lines) {
    }

    /** Chiffrage pose par la console. */
    public record Pricing(BigDecimal subtotalHt, BigDecimal discountPct, BigDecimal discountHt, BigDecimal totalHt,
                          BigDecimal vat, BigDecimal totalTtc) {
    }

    public String nextReference(int year) {
        long seq = db.sql("SELECT nextval('quote_reference_seq')").query(Long.class).single();
        return "DEV-%d-%04d".formatted(year, seq);
    }

    public long insert(NewQuote q) {
        Map<String, Object> params = new HashMap<>();
        params.put("reference", q.reference());
        params.put("org", q.organizationId());
        params.put("company", q.company());
        params.put("ice", q.ice());
        params.put("name", q.contactName());
        params.put("email", q.email());
        params.put("phone", q.phone());
        params.put("labType", q.laboratoryType());
        params.put("city", q.deliveryCity());
        params.put("deadline", q.deadline());
        params.put("budget", q.budget());
        params.put("comment", q.comment());
        params.put("visit", q.needsTechnicalVisit());
        long id = db.sql("""
                        INSERT INTO quote (reference, organization_id, status, contact_company, contact_ice,
                                           contact_name, contact_email, contact_phone, laboratory_type,
                                           delivery_city, deadline, budget_band, comment, needs_technical_visit)
                        VALUES (:reference, :org, 'brouillon', :company, :ice, :name, :email, :phone, :labType,
                                :city, CAST(:deadline AS date), :budget, :comment, :visit)
                        RETURNING id
                        """)
                .params(params)
                .query(Long.class)
                .single();
        int position = 0;
        for (QuoteLineRequest line : q.lines()) {
            db.sql("""
                            INSERT INTO quote_line (quote_id, ref_snapshot, name_snapshot, quantity, position)
                            VALUES (:quote, :ref, :name, :qty, :pos)
                            """)
                    .param("quote", id)
                    .param("ref", line.ref() == null ? "" : line.ref().trim())
                    .param("name", line.label().trim())
                    .param("qty", line.quantity())
                    .param("pos", position++)
                    .update();
        }
        return id;
    }

    /** Demandes envoyees par cette adresse depuis l'instant donne. */
    public int countSince(String email, Instant since) {
        return db.sql("SELECT count(*) FROM quote WHERE contact_email = CAST(:email AS citext) AND created_at >= :since")
                .param("email", email)
                .param("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC))
                .query(Integer.class)
                .single();
    }

    /**
     * Statut affiche : un devis envoye dont la validite est passee est
     * « expiree », sans tache planifiee, comme les factures en retard.
     */
    private static final String COLUMNS = """
            SELECT q.id, q.reference,
                   CASE WHEN q.status IN ('envoyee', 'en-negociation') AND q.valid_until < :today
                        THEN 'expiree' ELSE q.status::text END AS status,
                   q.contact_company, q.contact_ice, q.contact_name, q.contact_email::text AS contact_email,
                   q.contact_phone, q.laboratory_type, q.delivery_city, q.deadline, q.budget_band, q.comment,
                   q.needs_technical_visit, q.subtotal_ht, q.total_ht, q.negotiated_discount_pct,
                   q.valid_until, q.issued_at, q.created_at
            FROM quote q
            """;

    /** organizationId null : tous les devis (administration). */
    public List<QuoteView> list(Long organizationId, LocalDate today) {
        String where = organizationId == null ? "" : " WHERE q.organization_id = :org";
        var spec = db.sql(COLUMNS + where + " ORDER BY q.created_at DESC LIMIT 500").param("today", today);
        if (organizationId != null) {
            spec = spec.param("org", organizationId);
        }
        List<Row> rows = spec.query(QuoteRepository::row).list();
        return withLines(rows);
    }

    public Optional<QuoteView> find(long id, LocalDate today) {
        List<Row> rows = db.sql(COLUMNS + " WHERE q.id = :id").param("id", id).param("today", today)
                .query(QuoteRepository::row).list();
        return withLines(rows).stream().findFirst();
    }

    /** @return false si le devis n'existe pas */
    public boolean update(long id, String status, Pricing pricing, LocalDate validUntil, boolean markIssued) {
        Map<String, Object> params = new HashMap<>();
        params.put("id", id);
        params.put("status", status);
        params.put("hasPricing", pricing != null);
        params.put("subtotal", pricing == null ? null : pricing.subtotalHt());
        params.put("pct", pricing == null ? null : pricing.discountPct());
        params.put("discount", pricing == null ? null : pricing.discountHt());
        params.put("total", pricing == null ? null : pricing.totalHt());
        params.put("vat", pricing == null ? null : pricing.vat());
        params.put("ttc", pricing == null ? null : pricing.totalTtc());
        params.put("validUntil", validUntil);
        params.put("issue", markIssued);
        return db.sql("""
                        UPDATE quote SET
                          status = CAST(:status AS quote_status),
                          subtotal_ht = CASE WHEN :hasPricing THEN CAST(:subtotal AS numeric) ELSE subtotal_ht END,
                          negotiated_discount_pct = CASE WHEN :hasPricing THEN CAST(:pct AS numeric) ELSE negotiated_discount_pct END,
                          discount_amount_ht = CASE WHEN :hasPricing THEN CAST(:discount AS numeric) ELSE discount_amount_ht END,
                          total_ht = CASE WHEN :hasPricing THEN CAST(:total AS numeric) ELSE total_ht END,
                          vat_amount = CASE WHEN :hasPricing THEN CAST(:vat AS numeric) ELSE vat_amount END,
                          total_ttc = CASE WHEN :hasPricing THEN CAST(:ttc AS numeric) ELSE total_ttc END,
                          valid_until = COALESCE(CAST(:validUntil AS date), valid_until),
                          issued_at = CASE WHEN :issue AND issued_at IS NULL THEN now() ELSE issued_at END,
                          updated_at = now()
                        WHERE id = :id
                        """)
                .params(params)
                .update() == 1;
    }

    /** Montant HT avant remise deja enregistre, pour un changement de statut sans nouveau chiffrage. */
    public BigDecimal subtotal(long id) {
        return db.sql("SELECT subtotal_ht FROM quote WHERE id = :id").param("id", id)
                .query(BigDecimal.class).optional().orElse(BigDecimal.ZERO);
    }

    // --- Lecture -------------------------------------------------------------

    private record Row(long id, QuoteView view) {
    }

    private List<QuoteView> withLines(List<Row> rows) {
        if (rows.isEmpty()) {
            return List.of();
        }
        Map<Long, List<QuoteLineView>> lines = new LinkedHashMap<>();
        rows.forEach(row -> lines.put(row.id(), new ArrayList<>()));
        db.sql("""
                        SELECT quote_id, ref_snapshot, name_snapshot, quantity, unit_price_ht
                        FROM quote_line WHERE quote_id IN (:ids) ORDER BY quote_id, position
                        """)
                .param("ids", List.copyOf(lines.keySet()))
                .query((rs, n) -> {
                    lines.get(rs.getLong("quote_id")).add(new QuoteLineView(
                            rs.getString("ref_snapshot"),
                            rs.getString("name_snapshot"),
                            rs.getInt("quantity"),
                            rs.getBigDecimal("unit_price_ht")));
                    return null;
                })
                .list();
        return rows.stream().map(row -> {
            QuoteView v = row.view();
            return new QuoteView(v.id(), v.reference(), v.date(), v.validUntil(), v.status(), v.customerCompany(),
                    lines.get(row.id()), v.subtotalHt(), v.totalHt(), v.negotiatedDiscount(), v.contactName(),
                    v.email(), v.phone(), v.ice(), v.laboratoryType(), v.deliveryCity(), v.deadline(), v.budget(),
                    v.comment(), v.needsTechnicalVisit(), v.createdAt(), v.issuedAt());
        }).toList();
    }

    private static Row row(ResultSet rs, int n) throws SQLException {
        OffsetDateTime created = rs.getObject("created_at", OffsetDateTime.class);
        OffsetDateTime issued = rs.getObject("issued_at", OffsetDateTime.class);
        LocalDate validUntil = rs.getObject("valid_until", LocalDate.class);
        LocalDate deadline = rs.getObject("deadline", LocalDate.class);
        long id = rs.getLong("id");
        return new Row(id, new QuoteView(
                String.valueOf(id),
                rs.getString("reference"),
                created.atZoneSameInstant(MOROCCO).toLocalDate().toString(),
                validUntil == null ? null : validUntil.toString(),
                rs.getString("status"),
                rs.getString("contact_company"),
                List.of(),
                rs.getBigDecimal("subtotal_ht"),
                rs.getBigDecimal("total_ht"),
                rs.getBigDecimal("negotiated_discount_pct"),
                rs.getString("contact_name"),
                rs.getString("contact_email"),
                rs.getString("contact_phone"),
                rs.getString("contact_ice"),
                rs.getString("laboratory_type"),
                rs.getString("delivery_city"),
                deadline == null ? null : deadline.toString(),
                rs.getString("budget_band"),
                rs.getString("comment"),
                rs.getBoolean("needs_technical_visit"),
                created.toInstant().toString(),
                issued == null ? null : issued.toInstant().toString()));
    }
}
