-- =============================================================================
-- identity-service — réinitialisation EXCEPTIONNELLE du MFA d'un administrateur
-- (dernier recours : téléphone ET codes de récupération perdus, et AUCUN autre
-- administrateur pour le faire depuis la console, page « Sécurité »).
--
-- Procédure à deux personnes (ops/README.md, section 3) : l'identité du
-- demandeur est vérifiée hors ligne, une sauvegarde est faite, un ticket est
-- ouvert. À lancer à la main, jamais par Flyway :
--
--   docker exec -i labeco-postgres psql -U labeco -d labeco_identity -v ON_ERROR_STOP=1 \
--     -v email='admin@entreprise.example' -v operateur='Prénom Nom' -v ticket='OPS-1234' \
--     < backend/services/identity-service/ops/mfa-exceptional-reset.sql
--
-- Effet, dans UNE transaction, pour ce seul administrateur :
--   - facteur TOTP, codes de récupération et étapes de connexion supprimés ou clos ;
--   - mot de passe remplacé par une valeur inutilisable (aucun haché BCrypt ne
--     lui correspond) et liens de réinitialisation en cours annulés ;
--   - une ligne EXCEPTIONAL_RESET au journal de sécurité (opérateur, ticket).
-- Aucun contournement : il faut ENSUITE la boîte mail du compte (« Mot de passe
-- oublié »), puis configurer un nouveau MFA à la connexion, avant toute session
-- d'administration. Rien d'autre n'est modifié ; rien n'est supprimé du compte.
-- =============================================================================
\set ON_ERROR_STOP on

BEGIN;

-- Le compte doit exister et être un administrateur : sinon \gset échoue et tout s'arrête.
SELECT id AS cible FROM app_user WHERE email = :'email' AND role = 'admin' \gset

INSERT INTO security_event (user_id, event_type, detail)
VALUES (:cible, 'EXCEPTIONAL_RESET',
        'procedure hors application (ops/mfa-exceptional-reset.sql) ; operateur : ' || :'operateur'
        || ' ; ticket : ' || :'ticket');

DELETE FROM mfa_recovery_code WHERE user_id = :cible;
DELETE FROM user_mfa WHERE user_id = :cible;
UPDATE mfa_challenge SET used_at = now() WHERE user_id = :cible AND used_at IS NULL;
UPDATE password_reset_token SET used_at = now() WHERE user_id = :cible AND used_at IS NULL;
UPDATE app_user
SET password_hash   = '!reinitialisation-mfa-' || md5(random()::text || clock_timestamp()::text),
    failed_attempts = 0,
    locked_until    = NULL,
    updated_at      = now()
WHERE id = :cible;

-- Contrôle avant validation : plus de facteur, plus de code, événement inscrit.
SELECT u.email,
       (SELECT count(*) FROM user_mfa m WHERE m.user_id = u.id)          AS facteur_restant,
       (SELECT count(*) FROM mfa_recovery_code c WHERE c.user_id = u.id) AS codes_restants,
       (SELECT count(*) FROM security_event e
         WHERE e.user_id = u.id AND e.event_type = 'EXCEPTIONAL_RESET')  AS evenements
FROM app_user u WHERE u.id = :cible;

COMMIT;
