-- =============================================================================
-- identity-service — comptes de démonstration : DIAGNOSTIC (lecture seule)
--
-- À lancer à la main sur la base labeco_identity, jamais par Flyway (ce
-- dossier n'est pas dans le classpath). Ne modifie rien. Voir ops/README.md.
--
--   docker exec -i labeco-postgres psql -U labeco -d labeco_identity \
--     -v ON_ERROR_STOP=1 < backend/services/identity-service/ops/demo-accounts-check.sql
-- =============================================================================

-- 1. La migration de démonstration a-t-elle été appliquée à cette base ?
--    Aucune ligne : jamais de comptes de démonstration ici, rien à faire
--    (et la requête 3 échouerait : pgcrypto n'a pas été installé).
SELECT version, description, installed_on, success
FROM flyway_schema_history
WHERE version = '1000';

-- 2. Administrateurs actifs AUTRES que la démonstration. Zéro : créez d'abord
--    le vrai administrateur (BOOTSTRAP_ADMIN_EMAIL) avant de désactiver
--    admin@labeco.ma, sinon plus personne n'ouvre la console.
SELECT count(*) AS autres_admins_actifs
FROM app_user
WHERE role = 'admin'
  AND is_active
  AND email NOT IN ('admin@labeco.ma', 'client@labeco.ma');

-- 3. Les deux comptes de démonstration, et s'ils ont encore le mot de passe
--    public (« mot_de_passe_public » = true) : seuls ceux-là seront désactivés.
SELECT u.id,
       u.public_id,
       u.email,
       u.role,
       u.is_active,
       u.organization_id,
       u.last_login_at,
       u.created_at,
       u.password_hash = crypt('labeco', u.password_hash) AS mot_de_passe_public
FROM app_user u
WHERE u.email IN ('admin@labeco.ma', 'client@labeco.ma')
ORDER BY u.id;
