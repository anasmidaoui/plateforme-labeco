package ma.labeco.inventory.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Depots, crees et geres depuis la console d'administration. */
@Repository
public class WarehouseRepository {

    private final JdbcClient db;

    public WarehouseRepository(JdbcClient db) {
        this.db = db;
    }

    /**
     * @param references    references ayant du stock dans ce depot
     * @param unitsOnHand   unites en stock, toutes references confondues
     * @param unitsReserved unites reservees par des commandes en cours
     */
    public record WarehouseView(String code, String name, String city, int references, int unitsOnHand,
                                int unitsReserved) {
    }

    private static final String VIEW = """
            SELECT w.code, w.name, w.city,
                   count(s.variant_id) FILTER (WHERE s.qty_on_hand > 0)::int AS refs,
                   COALESCE(sum(s.qty_on_hand), 0)::int                      AS on_hand,
                   COALESCE(sum(s.qty_reserved), 0)::int                     AS reserved
            FROM warehouse w
            LEFT JOIN stock s ON s.warehouse_id = w.id
            WHERE w.is_active
            """;

    /** Dans l'ordre de creation : c'est aussi l'ordre de l'editeur de stock. */
    public List<WarehouseView> list() {
        return db.sql(VIEW + " GROUP BY w.id ORDER BY w.id").query(WarehouseRepository::map).list();
    }

    public Optional<WarehouseView> find(String code) {
        return db.sql(VIEW + " AND w.code = :code GROUP BY w.id")
                .param("code", code)
                .query(WarehouseRepository::map)
                .optional();
    }

    /** Actif ou non : le code est unique dans la table. */
    public boolean codeTaken(String code) {
        return db.sql("SELECT 1 FROM warehouse WHERE code = :code")
                .param("code", code)
                .query(Integer.class)
                .optional()
                .isPresent();
    }

    public void create(String code, String name, String city) {
        db.sql("INSERT INTO warehouse (code, name, city) VALUES (:code, :name, :city)")
                .param("code", code)
                .param("name", name)
                .param("city", city)
                .update();
    }

    /** @return false si le depot n'existe pas */
    public boolean update(String code, String name, String city) {
        return db.sql("UPDATE warehouse SET name = :name, city = :city WHERE code = :code AND is_active")
                .param("code", code)
                .param("name", name)
                .param("city", city)
                .update() == 1;
    }

    public int openReservations(String code) {
        return db.sql("""
                        SELECT count(*) FROM stock_reservation r
                        JOIN warehouse w ON w.id = r.warehouse_id
                        WHERE w.code = :code AND r.released_at IS NULL
                        """)
                .param("code", code)
                .query(Integer.class)
                .single();
    }

    /**
     * Les reservations deja liberees partent avec le depot (elles le
     * bloqueraient, ON DELETE RESTRICT), ses lignes de stock a zero aussi
     * (ON DELETE CASCADE). L'appelant a verifie qu'il etait vide.
     */
    public void delete(String code) {
        db.sql("""
                        DELETE FROM stock_reservation r
                        USING warehouse w
                        WHERE w.id = r.warehouse_id AND w.code = :code AND r.released_at IS NOT NULL
                        """)
                .param("code", code)
                .update();
        db.sql("DELETE FROM warehouse WHERE code = :code").param("code", code).update();
    }

    private static WarehouseView map(ResultSet rs, int row) throws SQLException {
        return new WarehouseView(
                rs.getString("code"),
                rs.getString("name"),
                rs.getString("city"),
                rs.getInt("refs"),
                rs.getInt("on_hand"),
                rs.getInt("reserved"));
    }
}
