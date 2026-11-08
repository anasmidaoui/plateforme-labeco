package ma.labeco.identity.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import ma.labeco.identity.api.dto.SiteDtos.SiteRequest;
import ma.labeco.identity.api.dto.SiteDtos.SiteView;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Adresses d'un laboratoire (organization_site). Chaque requete est bornee a
 * l'organisation : un client ne voit ni ne modifie les sites d'un autre.
 * Un site supprime est desactive (is_active), jamais efface.
 */
@Repository
public class SiteRepository {

    private final JdbcClient db;

    public SiteRepository(JdbcClient db) {
        this.db = db;
    }

    private static final String COLUMNS = """
            SELECT id, label, contact_name, phone, address_line1, city, postal_code, is_default_delivery
            FROM organization_site
            WHERE organization_id = :org AND is_active
            """;

    /** Le site principal d'abord, puis les autres dans leur ordre de creation. */
    public List<SiteView> list(long organizationId) {
        return db.sql(COLUMNS + " ORDER BY is_default_delivery DESC, created_at, id")
                .param("org", organizationId)
                .query(SiteRepository::map)
                .list();
    }

    public Optional<SiteView> find(long organizationId, long siteId) {
        return db.sql(COLUMNS + " AND id = :id")
                .param("org", organizationId)
                .param("id", siteId)
                .query(SiteRepository::map)
                .optional();
    }

    public int countActive(long organizationId) {
        return db.sql("SELECT count(*) FROM organization_site WHERE organization_id = :org AND is_active")
                .param("org", organizationId)
                .query(Integer.class)
                .single();
    }

    /** Le premier site d'un laboratoire est son site principal, en livraison comme en facturation. */
    public long create(long organizationId, SiteRequest site, boolean main) {
        Map<String, Object> params = fields(site);
        params.put("org", organizationId);
        params.put("main", main);
        return db.sql("""
                        INSERT INTO organization_site (organization_id, label, contact_name, phone, address_line1,
                                                       city, postal_code, is_default_delivery, is_default_billing)
                        VALUES (:org, :label, :contact, :phone, :address, :city, :postal, :main, :main)
                        RETURNING id
                        """)
                .params(params)
                .query(Long.class)
                .single();
    }

    /** @return false si le site n'existe pas pour ce laboratoire */
    public boolean update(long organizationId, long siteId, SiteRequest site) {
        Map<String, Object> params = fields(site);
        params.put("org", organizationId);
        params.put("id", siteId);
        return db.sql("""
                        UPDATE organization_site
                        SET label = :label, contact_name = :contact, phone = :phone, address_line1 = :address,
                            city = :city, postal_code = :postal
                        WHERE organization_id = :org AND id = :id AND is_active
                        """)
                .params(params)
                .update() == 1;
    }

    /**
     * Deux requetes, dans la transaction de l'appelant : l'index unique sur le
     * site de livraison par defaut refuserait deux sites principaux, meme un
     * instant au milieu d'une seule requete.
     */
    public void setMain(long organizationId, long siteId) {
        db.sql("""
                        UPDATE organization_site SET is_default_delivery = false, is_default_billing = false
                        WHERE organization_id = :org AND (is_default_delivery OR is_default_billing)
                        """)
                .param("org", organizationId)
                .update();
        db.sql("""
                        UPDATE organization_site SET is_default_delivery = true, is_default_billing = true
                        WHERE organization_id = :org AND id = :id AND is_active
                        """)
                .param("org", organizationId)
                .param("id", siteId)
                .update();
    }

    /** Le site principal n'est jamais desactive ici : l'appelant l'a deja refuse. */
    public void deactivate(long organizationId, long siteId) {
        db.sql("""
                        UPDATE organization_site SET is_active = false
                        WHERE organization_id = :org AND id = :id AND NOT is_default_delivery
                        """)
                .param("org", organizationId)
                .param("id", siteId)
                .update();
    }

    private static Map<String, Object> fields(SiteRequest site) {
        Map<String, Object> params = new HashMap<>();
        params.put("label", site.label());
        params.put("contact", site.contactName());
        params.put("phone", site.phone());
        params.put("address", site.address());
        params.put("city", site.city());
        params.put("postal", site.postalCode());
        return params;
    }

    private static SiteView map(ResultSet rs, int row) throws SQLException {
        return new SiteView(
                String.valueOf(rs.getLong("id")),
                rs.getString("label"),
                rs.getString("contact_name"),
                rs.getString("phone"),
                rs.getString("address_line1"),
                rs.getString("city"),
                rs.getString("postal_code"),
                rs.getBoolean("is_default_delivery"));
    }
}
