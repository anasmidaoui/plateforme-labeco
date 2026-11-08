package ma.labeco.identity.infrastructure;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import ma.labeco.identity.api.dto.ClientDtos.ClientView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Comptes clients vus par la console. Chaque requete se limite a role =
 * 'client' : un compte administrateur ne peut etre ni desactive ni supprime
 * par ici.
 */
@Repository
public class ClientRepository {

    private static final ZoneId MOROCCO = ZoneId.of("Africa/Casablanca");
    private static final DateTimeFormatter SHOWN = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final JdbcClient db;

    public ClientRepository(JdbcClient db) {
        this.db = db;
    }

    private static final String COLUMNS = """
            SELECT u.public_id, u.email::text AS email, u.first_name, u.last_name, u.phone, u.job_title,
                   u.org_role::text AS org_role, u.is_active, u.created_at, u.last_login_at,
                   o.name AS company, o.ice, o.status::text AS organization_status,
                   o.credit_limit, o.payment_terms_days,
                   s.city,
                   (SELECT count(*) FROM app_user c WHERE c.organization_id = u.organization_id)
                       AS organization_members
            FROM app_user u
            JOIN organization o           ON o.id = u.organization_id
            LEFT JOIN organization_site s ON s.organization_id = o.id AND s.is_default_delivery
            WHERE u.role = 'client'
            """;

    /** Les derniers inscrits d'abord. */
    public List<ClientView> all() {
        return db.sql(COLUMNS + " ORDER BY u.created_at DESC").query(ClientRepository::map).list();
    }

    public Optional<ClientView> find(UUID publicId) {
        return db.sql(COLUMNS + " AND u.public_id = :id").param("id", publicId)
                .query(ClientRepository::map).optional();
    }

    /** @return false si le compte n'existe pas ou n'est pas un client */
    public boolean validateOrganization(UUID publicId, BigDecimal creditLimit, int paymentTermsDays) {
        return db.sql("""
                        UPDATE organization o
                        SET status = 'active', credit_limit = :credit, payment_terms_days = :terms,
                            updated_at = now()
                        FROM app_user u
                        WHERE u.public_id = :id AND u.role = 'client' AND o.id = u.organization_id
                        """)
                .param("credit", creditLimit)
                .param("terms", paymentTermsDays)
                .param("id", publicId)
                .update() == 1;
    }

    /** @return l'id interne du compte, vide s'il n'existe pas ou n'est pas un client */
    public Optional<Long> setActive(UUID publicId, boolean active) {
        return db.sql("""
                        UPDATE app_user SET is_active = :active, updated_at = now()
                        WHERE public_id = :id AND role = 'client'
                        RETURNING id
                        """)
                .param("active", active)
                .param("id", publicId)
                .query(Long.class)
                .optional();
    }

    /**
     * Ses jetons de mot de passe oublie partent avec lui (ON DELETE CASCADE),
     * ses listes de favoris partagees restent au laboratoire.
     *
     * @return le laboratoire du compte supprime, vide s'il n'existait pas
     */
    public Optional<Long> delete(UUID publicId) {
        return db.sql("DELETE FROM app_user WHERE public_id = :id AND role = 'client' RETURNING organization_id")
                .param("id", publicId)
                .query(Long.class)
                .optional();
    }

    /**
     * Un laboratoire sans aucun compte est supprime, avec ses adresses et ses
     * favoris : sinon son ICE resterait pris et bloquerait une nouvelle inscription.
     *
     * @return true si le laboratoire a ete supprime
     */
    public boolean deleteOrganizationIfEmpty(long organizationId) {
        return db.sql("""
                        DELETE FROM organization o
                        WHERE o.id = :org
                          AND NOT EXISTS (SELECT 1 FROM app_user u WHERE u.organization_id = o.id)
                        """)
                .param("org", organizationId)
                .update() == 1;
    }

    private static ClientView map(ResultSet rs, int row) throws SQLException {
        OffsetDateTime created = rs.getObject("created_at", OffsetDateTime.class);
        OffsetDateTime lastLogin = rs.getObject("last_login_at", OffsetDateTime.class);
        return new ClientView(
                rs.getObject("public_id", UUID.class).toString(),
                rs.getString("email"),
                rs.getString("first_name"),
                rs.getString("last_name"),
                rs.getString("phone"),
                rs.getString("job_title"),
                rs.getString("org_role"),
                rs.getString("company"),
                rs.getString("ice"),
                rs.getString("city"),
                rs.getString("organization_status"),
                rs.getBigDecimal("credit_limit"),
                rs.getInt("payment_terms_days"),
                rs.getInt("organization_members"),
                rs.getBoolean("is_active"),
                shown(created),
                shown(lastLogin));
    }

    private static String shown(OffsetDateTime at) {
        return at == null ? null : at.atZoneSameInstant(MOROCCO).format(SHOWN);
    }
}
