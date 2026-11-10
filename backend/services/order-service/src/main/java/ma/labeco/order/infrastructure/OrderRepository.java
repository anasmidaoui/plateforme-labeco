package ma.labeco.order.infrastructure;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import ma.labeco.order.api.dto.OrderDtos.BillingData;
import ma.labeco.order.api.dto.OrderDtos.BillingLine;
import ma.labeco.order.api.dto.OrderDtos.FileLine;
import ma.labeco.order.api.dto.OrderDtos.Order;
import ma.labeco.order.api.dto.OrderDtos.OrderFile;
import ma.labeco.order.api.dto.OrderDtos.OrderLine;
import ma.labeco.order.api.dto.OrderDtos.StatusEvent;
import ma.labeco.order.domain.OrderStatus;
import ma.labeco.order.domain.OrderTotals;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Acces aux commandes en SQL direct, comme catalog-service : les enums
 * PostgreSQL se lisent et s'ecrivent simplement avec un cast, sans mapping JPA.
 */
@Repository
public class OrderRepository {

    private final JdbcClient db;

    public OrderRepository(JdbcClient db) {
        this.db = db;
    }

    private static final String ORDER_COLUMNS = """
            SELECT o.id, o.reference,
                   (o.placed_at AT TIME ZONE 'Africa/Casablanca')::date AS placed_on,
                   o.delivery_contact, o.billing_company, o.status::text AS status,
                   o.total_ht, o.total_ttc, o.payment_method::text AS payment_method,
                   o.delivery_address, o.delivery_postal_code, o.delivery_city,
                   o.tracking_number, o.expected_delivery_at
            FROM "order" o
            """;

    private record Header(long id, Order withoutLines) {
    }

    public List<Order> findAll() {
        return query("", Map.of());
    }

    public Optional<Order> findById(long id) {
        return query("WHERE o.id = :id", Map.of("id", id)).stream().findFirst();
    }

    /** organization_id vient du jeton (identity-service), jamais du corps de la requete. */
    public List<Order> findByOrganization(long organizationId) {
        return query("WHERE o.organization_id = :org", Map.of("org", organizationId));
    }

    public Optional<Order> findByIdForOrganization(long id, long organizationId) {
        return query("WHERE o.id = :id AND o.organization_id = :org", Map.of("id", id, "org", organizationId))
                .stream().findFirst();
    }

    private List<Order> query(String where, Map<String, ?> params) {
        List<Header> headers = db.sql(ORDER_COLUMNS + where + " ORDER BY o.placed_at DESC, o.id DESC")
                .params(params)
                .query((rs, n) -> new Header(rs.getLong("id"), new Order(
                        String.valueOf(rs.getLong("id")),
                        rs.getString("reference"),
                        rs.getObject("placed_on", LocalDate.class).toString(),
                        rs.getString("delivery_contact"),
                        rs.getString("billing_company"),
                        rs.getString("status"),
                        List.of(),
                        rs.getBigDecimal("total_ht"),
                        rs.getBigDecimal("total_ttc"),
                        rs.getString("payment_method"),
                        formatAddress(rs.getString("delivery_address"),
                                rs.getString("delivery_postal_code"),
                                rs.getString("delivery_city")),
                        rs.getString("tracking_number"),
                        Optional.ofNullable(rs.getObject("expected_delivery_at", LocalDate.class))
                                .map(LocalDate::toString).orElse(null))))
                .list();
        if (headers.isEmpty()) {
            return List.of();
        }

        // Une seule requete pour toutes les lignes, plutot qu'une par commande.
        Map<Long, List<OrderLine>> lines = db.sql("""
                        SELECT order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, lot_number
                        FROM order_line
                        WHERE order_id IN (:ids)
                        ORDER BY order_id, position, id
                        """)
                .param("ids", headers.stream().map(Header::id).toList())
                .query((rs, n) -> Map.entry(rs.getLong("order_id"), new OrderLine(
                        rs.getString("ref_snapshot"),
                        rs.getString("name_snapshot"),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("unit_price_ht"),
                        rs.getString("lot_number"))))
                .list().stream()
                .collect(Collectors.groupingBy(Map.Entry::getKey,
                        Collectors.mapping(Map.Entry::getValue, Collectors.toList())));

        return headers.stream()
                .map(h -> withLines(h.withoutLines(), lines.getOrDefault(h.id(), List.of())))
                .toList();
    }

    public Optional<BillingData> billingData(long id) {
        List<BillingLine> lines = db.sql("""
                        SELECT ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht
                        FROM order_line
                        WHERE order_id = :id
                        ORDER BY position, id
                        """)
                .param("id", id)
                .query((rs, n) -> new BillingLine(
                        rs.getString("ref_snapshot"),
                        rs.getString("name_snapshot"),
                        rs.getInt("quantity"),
                        rs.getBigDecimal("unit_price_ht"),
                        rs.getBigDecimal("tax_rate"),
                        rs.getBigDecimal("line_total_ht")))
                .list();
        return db.sql("""
                        SELECT id, reference, organization_id, status::text AS status,
                               payment_method::text AS payment_method, purchase_order_number,
                               billing_company, billing_ice, billing_address, billing_city,
                               subtotal_ht, volume_discount_ht, shipping_ht, total_ht, vat_amount, total_ttc
                        FROM "order"
                        WHERE id = :id
                        """)
                .param("id", id)
                .query((rs, n) -> new BillingData(
                        rs.getLong("id"),
                        rs.getString("reference"),
                        rs.getObject("organization_id", Long.class),
                        rs.getString("status"),
                        rs.getString("payment_method"),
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
                        lines))
                .optional();
    }

    public Optional<OrderStatus> statusOf(long id) {
        return db.sql("SELECT status::text FROM \"order\" WHERE id = :id")
                .param("id", id)
                .query(String.class)
                .optional()
                .flatMap(OrderStatus::fromCode);
    }

    public String nextReference(int year) {
        long seq = db.sql("SELECT nextval('order_reference_seq')").query(Long.class).single();
        return "CMD-%d-%04d".formatted(year, seq);
    }

    /** Donnees d'une commande a inserer, totaux deja calcules. */
    public record NewOrder(long organizationId, String reference, String paymentMethod, String purchaseOrderNumber,
                           String deliveryContact, String deliveryPhone, String deliveryAddress,
                           String deliveryCity, String deliveryPostalCode, String deliveryNotes,
                           String billingCompany, String billingIce, String billingAddress,
                           String billingCity, OrderTotals totals, List<NewLine> lines, String placedBy) {
    }

    /** @param variantId variante chez catalog-service : le stock est tenu par variante */
    public record NewLine(Long variantId, String ref, String name, int quantity, BigDecimal unitPriceHt,
                          BigDecimal taxRate) {
    }

    /**
     * Ligne vue par le stock.
     *
     * @param variantId null pour une commande passee avant que la variante ne
     *     soit enregistree : OrderService la retrouve alors par sa reference
     */
    public record StockedLine(String ref, String name, Long variantId, int quantity) {
    }

    /**
     * Parmi {@code refs}, celles qu'une commande LIVRÉE a apportées au laboratoire.
     * Lu par catalog-service : seul un laboratoire qui a reçu un produit peut le noter.
     */
    public List<String> deliveredRefs(long organizationId, Collection<String> refs) {
        if (refs.isEmpty()) {
            return List.of();
        }
        return db.sql("""
                        SELECT DISTINCT l.ref_snapshot
                        FROM order_line l
                        JOIN "order" o ON o.id = l.order_id
                        WHERE o.organization_id = :org
                          AND o.status = 'livree'
                          AND l.ref_snapshot IN (:refs)
                        ORDER BY l.ref_snapshot
                        """)
                .param("org", organizationId)
                .param("refs", refs)
                .query(String.class)
                .list();
    }

    public List<StockedLine> stockedLines(long orderId) {
        return db.sql("""
                        SELECT ref_snapshot, name_snapshot, variant_id, quantity
                        FROM order_line
                        WHERE order_id = :id
                        ORDER BY position, id
                        """)
                .param("id", orderId)
                .query((rs, n) -> new StockedLine(
                        rs.getString("ref_snapshot"),
                        rs.getString("name_snapshot"),
                        rs.getObject("variant_id", Long.class),
                        rs.getInt("quantity")))
                .list();
    }

    public long insert(NewOrder o) {
        long id = db.sql("""
                        INSERT INTO "order" (organization_id, reference, payment_method, purchase_order_number,
                            delivery_contact, delivery_phone, delivery_address, delivery_city,
                            delivery_postal_code, delivery_notes, billing_company, billing_ice,
                            billing_address, billing_city, subtotal_ht, volume_discount_ht,
                            shipping_ht, total_ht, vat_amount, total_ttc)
                        VALUES (:org, :reference, :payment::payment_method, :po,
                            :contact, :phone, :address, :city, :postal, :notes,
                            :company, :ice, :billingAddress, :billingCity,
                            :subtotal, :discount, :shipping, :totalHt, :vat, :totalTtc)
                        RETURNING id
                        """)
                .param("org", o.organizationId())
                .param("reference", o.reference())
                .param("payment", o.paymentMethod())
                .param("po", o.purchaseOrderNumber())
                .param("contact", o.deliveryContact())
                .param("phone", o.deliveryPhone())
                .param("address", o.deliveryAddress())
                .param("city", o.deliveryCity())
                .param("postal", o.deliveryPostalCode())
                .param("notes", o.deliveryNotes())
                .param("company", o.billingCompany())
                .param("ice", o.billingIce())
                .param("billingAddress", o.billingAddress())
                .param("billingCity", o.billingCity())
                .param("subtotal", o.totals().subtotalHt().amount())
                .param("discount", o.totals().volumeDiscount().amount())
                .param("shipping", o.totals().shippingHt().amount())
                .param("totalHt", o.totals().totalHt().amount())
                .param("vat", o.totals().vatAmount().amount())
                .param("totalTtc", o.totals().totalTtc().amount())
                .query(Long.class)
                .single();

        int position = 0;
        for (NewLine line : o.lines()) {
            db.sql("""
                            INSERT INTO order_line (order_id, variant_id, ref_snapshot, name_snapshot, quantity,
                                unit_price_ht, tax_rate, line_total_ht, position)
                            VALUES (:orderId, :variant, :ref, :name, :qty, :price, :tax, :total, :position)
                            """)
                    .param("orderId", id)
                    .param("variant", line.variantId())
                    .param("ref", line.ref())
                    .param("name", line.name())
                    .param("qty", line.quantity())
                    .param("price", line.unitPriceHt())
                    .param("tax", line.taxRate())
                    .param("total", line.unitPriceHt().multiply(BigDecimal.valueOf(line.quantity())))
                    .param("position", position++)
                    .update();
        }
        recordHistory(id, null, OrderStatus.EN_ATTENTE, "Commande passée en ligne", o.placedBy());
        return id;
    }

    /**
     * Change le statut seulement s'il vaut encore {@code from} : deux
     * administrateurs qui cliquent en meme temps ne peuvent pas sauter une etape.
     *
     * @return false si le statut a change entre-temps
     */
    /** @param actor e-mail de l'administrateur, inscrit à l'historique */
    public boolean updateStatus(long id, OrderStatus from, OrderStatus to, String note, String actor) {
        int updated = db.sql("""
                        UPDATE "order"
                        SET status       = :to::order_status,
                            shipped_at   = CASE WHEN :to = 'expediee' THEN now() ELSE shipped_at END,
                            delivered_at = CASE WHEN :to = 'livree'   THEN now() ELSE delivered_at END,
                            updated_at   = now()
                        WHERE id = :id AND status = :from::order_status
                        """)
                .param("id", id)
                .param("from", from.code())
                .param("to", to.code())
                .update();
        if (updated == 1) {
            recordHistory(id, from, to, note, actor);
        }
        return updated == 1;
    }

    private void recordHistory(long orderId, OrderStatus from, OrderStatus to, String note, String actor) {
        db.sql("""
                        INSERT INTO order_status_history (order_id, from_status, to_status, note, actor)
                        VALUES (:id, CAST(:from AS order_status), :to::order_status, :note, :actor)
                        """)
                .param("id", orderId)
                .param("from", from == null ? null : from.code())
                .param("to", to.code())
                .param("note", note)
                .param("actor", actor)
                .update();
    }

    /** Étapes de la commande, de la plus ancienne à la plus récente. */
    public List<StatusEvent> history(long orderId) {
        return db.sql("""
                        SELECT from_status::text AS from_status, to_status::text AS to_status, actor, note, changed_at
                        FROM order_status_history
                        WHERE order_id = :id
                        ORDER BY changed_at, id
                        """)
                .param("id", orderId)
                .query((rs, n) -> {
                    String from = rs.getString("from_status");
                    String to = rs.getString("to_status");
                    return new StatusEvent(from, label(from), to, label(to), rs.getString("actor"),
                            rs.getString("note"), rs.getObject("changed_at", OffsetDateTime.class).toInstant());
                })
                .list();
    }

    /** Dossier complet : client, livraison, facturation, montants, transport, lignes. */
    public Optional<OrderFile> file(long id) {
        List<FileLine> lines = db.sql("""
                        SELECT ref_snapshot, name_snapshot, packaging_snapshot, variant_id, quantity,
                               unit_price_ht, line_total_ht, lot_number
                        FROM order_line
                        WHERE order_id = :id
                        ORDER BY position, id
                        """)
                .param("id", id)
                .query((rs, n) -> new FileLine(rs.getString("ref_snapshot"), rs.getString("name_snapshot"),
                        rs.getString("packaging_snapshot"), rs.getObject("variant_id", Long.class),
                        rs.getInt("quantity"), rs.getBigDecimal("unit_price_ht"), rs.getBigDecimal("line_total_ht"),
                        rs.getString("lot_number")))
                .list();
        return db.sql("""
                        SELECT id, reference, status::text AS status, placed_at, payment_method::text AS payment_method,
                               purchase_order_number, delivery_contact, delivery_phone, delivery_address,
                               delivery_city, delivery_postal_code, delivery_notes, billing_company, billing_ice,
                               billing_address, billing_city, subtotal_ht, volume_discount_ht, shipping_ht,
                               total_ht, vat_amount, total_ttc, carrier, tracking_number, expected_delivery_at,
                               shipped_at, delivered_at
                        FROM "order"
                        WHERE id = :id
                        """)
                .param("id", id)
                .query((rs, n) -> new OrderFile(
                        rs.getLong("id"),
                        rs.getString("reference"),
                        rs.getString("status"),
                        label(rs.getString("status")),
                        instant(rs, "placed_at"),
                        rs.getString("payment_method"),
                        rs.getString("purchase_order_number"),
                        rs.getString("delivery_contact"),
                        rs.getString("delivery_phone"),
                        rs.getString("delivery_address"),
                        rs.getString("delivery_city"),
                        rs.getString("delivery_postal_code"),
                        rs.getString("delivery_notes"),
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
                        rs.getString("carrier"),
                        rs.getString("tracking_number"),
                        rs.getObject("expected_delivery_at", LocalDate.class),
                        instant(rs, "shipped_at"),
                        instant(rs, "delivered_at"),
                        lines))
                .optional();
    }

    private static String label(String code) {
        return code == null ? null : OrderStatus.fromCode(code).map(OrderStatus::label).orElse(code);
    }

    private static Instant instant(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        OffsetDateTime value = rs.getObject(column, OffsetDateTime.class);
        return value == null ? null : value.toInstant();
    }

    private static Order withLines(Order o, List<OrderLine> lines) {
        return new Order(o.id(), o.reference(), o.date(), o.customerName(), o.customerCompany(),
                o.status(), lines, o.totalHt(), o.totalTtc(), o.paymentMethod(),
                o.deliveryAddress(), o.tracking(), o.expectedDelivery());
    }

    /** « 12, rue Ibn Battouta, 20250 — Casablanca », format de la console. */
    static String formatAddress(String address, String postalCode, String city) {
        String street = postalCode == null || postalCode.isBlank() ? address : address + ", " + postalCode;
        return street + " — " + city;
    }
}
