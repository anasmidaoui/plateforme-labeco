package ma.labeco.billing.infrastructure;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import ma.labeco.billing.api.dto.InvoiceDtos.Invoice;
import ma.labeco.billing.api.dto.InvoiceDtos.InvoiceLine;
import ma.labeco.billing.api.dto.InvoiceDtos.Outstanding;
import ma.labeco.billing.domain.InvoiceStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Factures en SQL direct, comme les commandes : l'enum PostgreSQL se lit et
 * s'ecrit avec un cast, sans mapping JPA.
 *
 * <p>La date du jour est toujours passee en parametre (:today) plutot que lue
 * par CURRENT_DATE : le retard se juge sur le calendrier marocain, pas sur le
 * fuseau de la base.
 */
@Repository
public class InvoiceRepository {

    private static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");

    private final JdbcClient db;

    public InvoiceRepository(JdbcClient db) {
        this.db = db;
    }

    private static final String COLUMNS = """
            SELECT i.id, i.number, i.order_id, i.order_reference,
                   CASE WHEN i.status = 'emise' AND i.due_at < :today THEN 'en-retard'
                        ELSE i.status::text END AS status,
                   i.issued_at, i.due_at, i.paid_at, i.payment_method, i.payment_reference,
                   i.purchase_order_number, i.billing_company, i.billing_ice, i.billing_address,
                   i.billing_city, i.subtotal_ht, i.volume_discount_ht, i.shipping_ht,
                   i.total_ht, i.vat_amount, i.total_ttc, i.cancel_reason
            FROM invoice i
            """;

    private record Header(long id, Invoice withoutLines) {
    }

    public List<Invoice> findAll(LocalDate today) {
        return query("", Map.of("today", today));
    }

    /** organization_id vient du jeton, jamais de la requete. */
    public List<Invoice> findByOrganization(long organizationId, LocalDate today) {
        return query("WHERE i.organization_id = :org", Map.of("org", organizationId, "today", today));
    }

    public Optional<Invoice> findById(long id, LocalDate today) {
        return query("WHERE i.id = :id", Map.of("id", id, "today", today)).stream().findFirst();
    }

    public Optional<Invoice> findByIdForOrganization(long id, long organizationId, LocalDate today) {
        return query("WHERE i.id = :id AND i.organization_id = :org",
                Map.of("id", id, "org", organizationId, "today", today)).stream().findFirst();
    }

    private List<Invoice> query(String where, Map<String, ?> params) {
        List<Header> headers = db.sql(COLUMNS + where + " ORDER BY i.issued_at DESC, i.id DESC")
                .params(params)
                .query((rs, n) -> new Header(rs.getLong("id"), new Invoice(
                        String.valueOf(rs.getLong("id")),
                        rs.getString("number"),
                        String.valueOf(rs.getLong("order_id")),
                        rs.getString("order_reference"),
                        rs.getString("status"),
                        rs.getObject("issued_at", LocalDate.class).toString(),
                        Optional.ofNullable(rs.getObject("due_at", LocalDate.class))
                                .map(LocalDate::toString).orElse(null),
                        Optional.ofNullable(rs.getObject("paid_at", OffsetDateTime.class))
                                .map(paid -> paid.atZoneSameInstant(MOROCCO).toLocalDate().toString())
                                .orElse(null),
                        rs.getString("payment_method"),
                        rs.getString("payment_reference"),
                        rs.getString("purchase_order_number"),
                        rs.getString("billing_company"),
                        rs.getString("billing_ice"),
                        rs.getString("billing_address"),
                        rs.getString("billing_city"),
                        rs.getBigDecimal("subtotal_ht"),
                        rs.getBigDecimal("volume_discount_ht"),
                        rs.getBigDecimal("shipping_ht"),
                        rs.getBigDecimal("total_ht"),
                        rs.getBigDecimal("vat_amount"),
                        rs.getBigDecimal("total_ttc"),
                        rs.getString("cancel_reason"),
                        List.of())))
                .list();
        if (headers.isEmpty()) {
            return List.of();
        }

        // Une seule requete pour toutes les lignes, plutot qu'une par facture.
        Map<Long, List<InvoiceLine>> lines = db.sql("""
                        SELECT invoice_id, ref, name, quantity, unit_price_ht, tax_rate, line_total_ht
                        FROM invoice_line
                        WHERE invoice_id IN (:ids)
                        ORDER BY invoice_id, position, id
                        """)
                .param("ids", headers.stream().map(Header::id).toList())
                .query((rs, n) -> Map.entry(rs.getLong("invoice_id"), new InvoiceLine(
                        rs.getString("ref"),
                        rs.getString("name"),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("unit_price_ht"),
                        rs.getBigDecimal("tax_rate"),
                        rs.getBigDecimal("line_total_ht"))))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));

        return headers.stream()
                .map(h -> withLines(h.withoutLines(), lines.getOrDefault(h.id(), List.of())))
                .toList();
    }

    /** Facture en vigueur (non annulee) d'une commande. */
    public Optional<String> activeInvoiceNumber(long orderId) {
        return db.sql("SELECT number FROM invoice WHERE order_id = :order AND status <> 'annulee'")
                .param("order", orderId)
                .query(String.class)
                .optional();
    }

    /**
     * Prochain numero de l'annee. Le compteur est verrouille jusqu'a la fin de
     * la transaction : deux emissions simultanees prennent deux numeros
     * consecutifs, et une emission qui echoue rend le sien.
     */
    public int nextNumber(int year) {
        return db.sql("""
                        INSERT INTO invoice_counter (year, last_number) VALUES (:year, 1)
                        ON CONFLICT (year) DO UPDATE SET last_number = invoice_counter.last_number + 1
                        RETURNING last_number
                        """)
                .param("year", year)
                .query(Integer.class)
                .single();
    }

    /** Facture a enregistrer, tout recopie de la commande. */
    public record NewInvoice(long orderId, String orderReference, Long organizationId, String number,
                             LocalDate issuedAt, LocalDate dueAt, String paymentMethod, String purchaseOrderNumber,
                             String billingCompany, String billingIce, String billingAddress, String billingCity,
                             BigDecimal subtotalHt, BigDecimal volumeDiscount, BigDecimal shippingHt,
                             BigDecimal totalHt, BigDecimal vatAmount, BigDecimal totalTtc, List<InvoiceLine> lines) {
    }

    public long insert(NewInvoice invoice) {
        Map<String, Object> params = new HashMap<>();
        params.put("order", invoice.orderId());
        params.put("orderRef", invoice.orderReference());
        params.put("org", invoice.organizationId());
        params.put("number", invoice.number());
        params.put("issued", invoice.issuedAt());
        params.put("due", invoice.dueAt());
        params.put("payment", invoice.paymentMethod());
        params.put("po", invoice.purchaseOrderNumber());
        params.put("company", invoice.billingCompany());
        params.put("ice", invoice.billingIce());
        params.put("address", invoice.billingAddress());
        params.put("city", invoice.billingCity());
        params.put("subtotal", invoice.subtotalHt());
        params.put("discount", invoice.volumeDiscount());
        params.put("shipping", invoice.shippingHt());
        params.put("totalHt", invoice.totalHt());
        params.put("vat", invoice.vatAmount());
        params.put("totalTtc", invoice.totalTtc());
        long id = db.sql("""
                        INSERT INTO invoice (order_id, order_reference, organization_id, number, issued_at, due_at,
                            payment_method, purchase_order_number, billing_company, billing_ice,
                            billing_address, billing_city, subtotal_ht, volume_discount_ht, shipping_ht,
                            total_ht, vat_amount, total_ttc)
                        VALUES (:order, :orderRef, :org, :number, :issued, :due, :payment, :po, :company, :ice,
                            :address, :city, :subtotal, :discount, :shipping, :totalHt, :vat, :totalTtc)
                        RETURNING id
                        """)
                .params(params)
                .query(Long.class)
                .single();

        int position = 0;
        for (InvoiceLine line : invoice.lines()) {
            db.sql("""
                            INSERT INTO invoice_line (invoice_id, position, ref, name, quantity,
                                unit_price_ht, tax_rate, line_total_ht)
                            VALUES (:invoice, :position, :ref, :name, :qty, :price, :tax, :total)
                            """)
                    .param("invoice", id)
                    .param("position", position++)
                    .param("ref", line.ref())
                    .param("name", line.name())
                    .param("qty", line.quantity())
                    .param("price", line.unitPriceHt())
                    .param("tax", line.taxRate())
                    .param("total", line.lineTotalHt())
                    .update();
        }
        return id;
    }

    /** Statut enregistre (jamais « en-retard »), pour controler une transition. */
    public Optional<InvoiceStatus> storedStatus(long id) {
        return db.sql("SELECT status::text FROM invoice WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .optional()
                .flatMap(InvoiceStatus::fromCode);
    }

    /**
     * Regle ou annule, seulement si la facture est encore emise : deux
     * administrateurs qui cliquent en meme temps ne la reglent pas deux fois.
     *
     * @return false si elle a change entre-temps
     */
    public boolean close(long id, InvoiceStatus target, String note) {
        return db.sql("""
                        UPDATE invoice
                        SET status            = :target::invoice_status,
                            paid_at           = CASE WHEN :target = 'payee' THEN now() ELSE paid_at END,
                            payment_reference = CASE WHEN :target = 'payee' THEN CAST(:note AS text)
                                                     ELSE payment_reference END,
                            cancelled_at      = CASE WHEN :target = 'annulee' THEN now() ELSE cancelled_at END,
                            cancel_reason     = CASE WHEN :target = 'annulee' THEN CAST(:note AS text)
                                                     ELSE cancel_reason END
                        WHERE id = :id AND status = 'emise'
                        """)
                .param("id", id)
                .param("target", target.code())
                .param("note", note)
                .update() == 1;
    }

    public Outstanding outstanding(Long organizationId, LocalDate today) {
        String where = organizationId == null ? "" : " AND organization_id = :org";
        Map<String, Object> params = new HashMap<>();
        params.put("today", today);
        if (organizationId != null) {
            params.put("org", organizationId);
        }
        return db.sql("""
                        SELECT COALESCE(SUM(total_ttc), 0)                                AS outstanding,
                               COALESCE(SUM(total_ttc) FILTER (WHERE due_at < :today), 0) AS overdue,
                               count(*)                                                    AS open_count,
                               count(*) FILTER (WHERE due_at < :today)                     AS overdue_count
                        FROM invoice
                        WHERE status = 'emise'
                        """ + where)
                .params(params)
                .query((rs, n) -> new Outstanding(
                        rs.getBigDecimal("outstanding"),
                        rs.getBigDecimal("overdue"),
                        rs.getInt("open_count"),
                        rs.getInt("overdue_count")))
                .single();
    }

    private static Invoice withLines(Invoice i, List<InvoiceLine> lines) {
        return new Invoice(i.id(), i.number(), i.orderId(), i.orderReference(), i.status(), i.issuedAt(),
                i.dueAt(), i.paidAt(), i.paymentMethod(), i.paymentReference(), i.purchaseOrderNumber(),
                i.customerCompany(), i.customerIce(), i.billingAddress(), i.billingCity(), i.subtotalHt(),
                i.volumeDiscount(), i.shippingHt(), i.totalHt(), i.vatAmount(), i.totalTtc(), i.cancelReason(),
                lines);
    }
}
