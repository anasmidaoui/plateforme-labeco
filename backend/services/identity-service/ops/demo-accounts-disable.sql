-- =============================================================================
-- identity-service — DÉSACTIVATION des comptes de démonstration
--
-- À lancer à la main, après une sauvegarde et le diagnostic
-- (demo-accounts-check.sql), jamais par Flyway. Voir ops/README.md.
--
--   docker exec -i labeco-postgres psql -U labeco -d labeco_identity \
--     -v ON_ERROR_STOP=1 < backend/services/identity-service/ops/demo-accounts-disable.sql
--
-- Ne vise que admin@labeco.ma et client@labeco.ma QUAND ILS ONT ENCORE le mot
-- de passe public : un compte dont le mot de passe a été changé n'est pas
-- touché. Pour chacun :
--   - is_active = false : la connexion et le « mot de passe oublié » sont refusés ;
--   - mot de passe remplacé par un haché aléatoire que personne ne connaît :
--     même réactivé par erreur, le compte ne s'ouvre plus avec « labeco » ;
--   - liens « mot de passe oublié » en cours annulés, jetons de rafraîchissement révoqués.
-- Aucune ligne n'est supprimée : laboratoire, sites, favoris, commandes et
-- historiques gardent leurs références. Sans effet si on le relance.
-- =============================================================================

BEGIN;

WITH demo AS (
  UPDATE app_user
  SET is_active       = false,
      password_hash   = crypt(encode(gen_random_bytes(32), 'base64'), gen_salt('bf', 10)),
      failed_attempts = 0,
      locked_until    = NULL
  WHERE email IN ('admin@labeco.ma', 'client@labeco.ma')
    AND password_hash = crypt('labeco', password_hash)
  RETURNING id, public_id, email, role
), reset_links AS (
  UPDATE password_reset_token t
  SET used_at = now()
  FROM demo
  WHERE t.user_id = demo.id
    AND t.used_at IS NULL
  RETURNING t.id
), refresh AS (
  UPDATE refresh_token r
  SET revoked_at = now()
  FROM demo
  WHERE r.user_id = demo.id
    AND r.revoked_at IS NULL
  RETURNING r.id
)
SELECT demo.id,
       demo.public_id,
       demo.email,
       demo.role,
       (SELECT count(*) FROM reset_links) AS liens_reinitialisation_annules,
       (SELECT count(*) FROM refresh)     AS jetons_rafraichissement_revoques
FROM demo;

COMMIT;
