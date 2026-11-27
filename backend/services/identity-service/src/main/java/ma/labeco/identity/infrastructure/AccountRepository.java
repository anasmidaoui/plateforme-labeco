package ma.labeco.identity.infrastructure;

import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Comptes en SQL direct, comme order-service et catalog-service : les enums
 * PostgreSQL s'ecrivent avec un cast, sans mapping JPA.
 */
@Repository
public class AccountRepository {

    private final JdbcClient db;

    public AccountRepository(JdbcClient db) {
        this.db = db;
    }

    /** Un utilisateur avec son laboratoire, son site par defaut et son charge de compte. */
    public record Account(
            long id,
            UUID publicId,
            String email,
            String passwordHash,
            String firstName,
            String lastName,
            String phone,
            String jobTitle,
            String role,
            /** null pour un administrateur LabEco (contrainte app_user_org_consistency). */
            Long organizationId,
            boolean active,
            int failedAttempts,
            Instant lockedUntil,
            String company,
            String ice,
            String laboratoryType,
            String city,
            BigDecimal creditLimit,
            String accountManager,
            String organizationStatus,
            Integer paymentTermsDays) {
    }

    public record NewOrganization(String name, String slug, String ice, String laboratoryType) {
    }

    public record NewSite(String contactName, String phone, String address, String city, String postalCode) {
    }

    public record NewUser(String email, String passwordHash, String firstName, String lastName,
                          String phone, String jobTitle, long organizationId) {
    }

    private static final String ACCOUNT_COLUMNS = """
            SELECT u.id, u.public_id, u.email::text AS email, u.password_hash,
                   u.first_name, u.last_name, u.phone, u.job_title, u.role::text AS role,
                   u.organization_id, u.is_active, u.failed_attempts, u.locked_until,
                   o.name AS company, o.ice, o.laboratory_type, o.credit_limit,
                   o.status::text AS organization_status, o.payment_terms_days,
                   s.city,
                   NULLIF(trim(concat_ws(' ', m.first_name, m.last_name)), '') AS account_manager
            FROM app_user u
            LEFT JOIN organization o      ON o.id = u.organization_id
            LEFT JOIN organization_site s ON s.organization_id = o.id AND s.is_default_delivery
            LEFT JOIN app_user m          ON m.id = o.account_manager_id
            """;

    /** email est en citext : la comparaison ignore la casse, a condition de comparer en citext. */
    public Optional<Account> findByEmail(String email) {
        return db.sql(ACCOUNT_COLUMNS + "WHERE u.email = CAST(:email AS citext)")
                .param("email", email)
                .query(AccountRepository::account)
                .optional();
    }

    public Optional<Account> findById(long id) {
        return db.sql(ACCOUNT_COLUMNS + "WHERE u.id = :id")
                .param("id", id)
                .query(AccountRepository::account)
                .optional();
    }

    public Optional<Account> findByPublicId(UUID publicId) {
        return db.sql(ACCOUNT_COLUMNS + "WHERE u.public_id = :id")
                .param("id", publicId)
                .query(AccountRepository::account)
                .optional();
    }

    public boolean emailTaken(String email) {
        return exists("SELECT 1 FROM app_user WHERE email = CAST(:v AS citext)", email);
    }

    public boolean iceTaken(String ice) {
        return exists("SELECT 1 FROM organization WHERE ice = :v", ice);
    }

    public boolean slugTaken(String slug) {
        return exists("SELECT 1 FROM organization WHERE slug = :v", slug);
    }

    /** Un laboratoire inscrit en ligne attend la validation commerciale : encours nul d'ici la. */
    public long createOrganization(NewOrganization org) {
        return db.sql("""
                        INSERT INTO organization (name, slug, ice, laboratory_type)
                        VALUES (:name, :slug, :ice, :type)
                        RETURNING id
                        """)
                .param("name", org.name())
                .param("slug", org.slug())
                .param("ice", org.ice())
                .param("type", org.laboratoryType())
                .query(Long.class)
                .single();
    }

    /** L'adresse saisie a l'inscription sert a la fois a la livraison et a la facturation. */
    public void createDefaultSite(long organizationId, NewSite site) {
        db.sql("""
                        INSERT INTO organization_site (organization_id, label, contact_name, phone,
                                                       address_line1, city, postal_code,
                                                       is_default_delivery, is_default_billing)
                        VALUES (:org, 'Siège', :contact, :phone, :address, :city, :postal, true, true)
                        """)
                .param("org", organizationId)
                .param("contact", site.contactName())
                .param("phone", site.phone())
                .param("address", site.address())
                .param("city", site.city())
                .param("postal", site.postalCode())
                .update();
    }

    /** Le premier inscrit d'un laboratoire en est le proprietaire. */
    /**
     * Compte d'administration, sans laboratoire. Ouvert seulement par
     * l'amorçage du premier administrateur (AdminBootstrap), jamais par l'API.
     *
     * @return identifiant public du compte créé
     */
    public UUID createAdmin(String email, String passwordHash, String firstName, String lastName) {
        return db.sql("""
                        INSERT INTO app_user (email, password_hash, first_name, last_name, job_title, role)
                        VALUES (:email, :hash, :first, :last, 'Administrateur', 'admin'::user_role)
                        RETURNING public_id
                        """)
                .param("email", email)
                .param("hash", passwordHash)
                .param("first", firstName)
                .param("last", lastName)
                .query(UUID.class)
                .single();
    }

    public void createOwner(NewUser user) {
        db.sql("""
                        INSERT INTO app_user (email, password_hash, first_name, last_name, phone,
                                              job_title, role, organization_id, org_role)
                        VALUES (:email, :hash, :first, :last, :phone, :job,
                                'client'::user_role, :org, 'proprietaire'::org_role)
                        """)
                .param("email", user.email())
                .param("hash", user.passwordHash())
                .param("first", user.firstName())
                .param("last", user.lastName())
                .param("phone", user.phone())
                .param("job", user.jobTitle())
                .param("org", user.organizationId())
                .update();
    }

    public void recordFailedLogin(long userId, int failedAttempts, Instant lockedUntil) {
        db.sql("""
                        UPDATE app_user
                        SET failed_attempts = :attempts, locked_until = :until, updated_at = now()
                        WHERE id = :id
                        """)
                .param("attempts", failedAttempts)
                .param("until", lockedUntil == null ? null : OffsetDateTime.ofInstant(lockedUntil, ZoneOffset.UTC))
                .param("id", userId)
                .update();
    }

    /**
     * Mot de passe correct d'un administrateur : le compteur d'echecs du mot
     * de passe repart de zero, mais la connexion n'est pas encore faite (MFA).
     */
    public void clearFailedLogins(long userId) {
        db.sql("UPDATE app_user SET failed_attempts = 0, locked_until = NULL, updated_at = now() WHERE id = :id")
                .param("id", userId)
                .update();
    }

    public Optional<Instant> lastLoginAt(long userId) {
        return db.sql("SELECT last_login_at FROM app_user WHERE id = :id")
                .param("id", userId)
                .query((rs, row) -> {
                    OffsetDateTime at = rs.getObject("last_login_at", OffsetDateTime.class);
                    return at == null ? null : at.toInstant();
                })
                .optional();
    }

    /** Administrateurs, avec l'etat de leur MFA (sans aucun secret). */
    public record AdminSummary(UUID publicId, String email, String firstName, String lastName, boolean active,
                               Instant mfaActivatedAt, Instant lastLoginAt) {
    }

    public java.util.List<AdminSummary> admins() {
        return db.sql("""
                        SELECT u.public_id, u.email::text AS email, u.first_name, u.last_name, u.is_active,
                               m.activated_at, u.last_login_at
                        FROM app_user u LEFT JOIN user_mfa m ON m.user_id = u.id
                        WHERE u.role = 'admin'
                        ORDER BY u.last_name, u.first_name
                        """)
                .query((rs, row) -> {
                    OffsetDateTime activated = rs.getObject("activated_at", OffsetDateTime.class);
                    OffsetDateTime login = rs.getObject("last_login_at", OffsetDateTime.class);
                    return new AdminSummary(rs.getObject("public_id", UUID.class), rs.getString("email"),
                            rs.getString("first_name"), rs.getString("last_name"), rs.getBoolean("is_active"),
                            activated == null ? null : activated.toInstant(), login == null ? null : login.toInstant());
                })
                .list();
    }

    public void recordSuccessfulLogin(long userId) {
        db.sql("""
                        UPDATE app_user
                        SET failed_attempts = 0, locked_until = NULL, last_login_at = now(), updated_at = now()
                        WHERE id = :id
                        """)
                .param("id", userId)
                .update();
    }

    // --- Mot de passe oublie -------------------------------------------------

    public void createResetToken(long userId, String tokenHash, Instant expiresAt) {
        db.sql("""
                        INSERT INTO password_reset_token (user_id, token_hash, expires_at)
                        VALUES (:user, :hash, :expires)
                        """)
                .param("user", userId)
                .param("hash", tokenHash)
                .param("expires", OffsetDateTime.ofInstant(expiresAt, ZoneOffset.UTC))
                .update();
    }

    /** Une demande recente existe deja : on n'envoie pas un e-mail par clic. */
    public boolean resetRequestedSince(long userId, Instant since) {
        return db.sql("SELECT 1 FROM password_reset_token WHERE user_id = :user AND created_at > :since LIMIT 1")
                .param("user", userId)
                .param("since", OffsetDateTime.ofInstant(since, ZoneOffset.UTC))
                .query(Integer.class)
                .optional()
                .isPresent();
    }

    /** Utilisateur d'un lien encore valable : ni expire, ni deja utilise. */
    public Optional<Long> findUserOfUsableResetToken(String tokenHash, Instant now) {
        return db.sql("""
                        SELECT user_id FROM password_reset_token
                        WHERE token_hash = :hash AND used_at IS NULL AND expires_at > :now
                        """)
                .param("hash", tokenHash)
                .param("now", OffsetDateTime.ofInstant(now, ZoneOffset.UTC))
                .query(Long.class)
                .optional();
    }

    /** Tous les liens en cours deviennent inutilisables, pas seulement celui qui a servi. */
    public void consumeResetTokens(long userId) {
        db.sql("UPDATE password_reset_token SET used_at = now() WHERE user_id = :user AND used_at IS NULL")
                .param("user", userId)
                .update();
    }

    /** Un nouveau mot de passe leve aussi le verrou pose par les echecs de connexion. */
    public void changePassword(long userId, String passwordHash) {
        db.sql("""
                        UPDATE app_user
                        SET password_hash = :hash, failed_attempts = 0, locked_until = NULL, updated_at = now()
                        WHERE id = :id
                        """)
                .param("hash", passwordHash)
                .param("id", userId)
                .update();
    }

    private boolean exists(String sql, String value) {
        return db.sql(sql).param("v", value).query(Integer.class).optional().isPresent();
    }

    private static Account account(ResultSet rs, int row) throws SQLException {
        OffsetDateTime lockedUntil = rs.getObject("locked_until", OffsetDateTime.class);
        return new Account(
                rs.getLong("id"),
                rs.getObject("public_id", UUID.class),
                rs.getString("email"),
                rs.getString("password_hash"),
                rs.getString("first_name"),
                rs.getString("last_name"),
                rs.getString("phone"),
                rs.getString("job_title"),
                rs.getString("role"),
                rs.getObject("organization_id", Long.class),
                rs.getBoolean("is_active"),
                rs.getInt("failed_attempts"),
                lockedUntil == null ? null : lockedUntil.toInstant(),
                rs.getString("company"),
                rs.getString("ice"),
                rs.getString("laboratory_type"),
                rs.getString("city"),
                rs.getBigDecimal("credit_limit"),
                rs.getString("account_manager"),
                rs.getString("organization_status"),
                rs.getObject("payment_terms_days", Integer.class));
    }
}
