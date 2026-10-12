-- =============================================================================
-- identity-service — comptes de demonstration
--
-- Les deux comptes affiches sur l'ecran de connexion, mot de passe « labeco ».
-- Memes personnes et meme laboratoire que les commandes de demonstration
-- d'order-service.
--
-- Le mot de passe est hache par pgcrypto (crypt + gen_salt('bf')) : du BCrypt
-- au format $2a$, que BCryptPasswordEncoder verifie tel quel. Aucun hache
-- n'est ecrit en dur ici.
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS pgcrypto;

WITH staff AS (
  INSERT INTO app_user (email, password_hash, first_name, last_name, phone, job_title,
                        role, email_verified_at)
  VALUES ('admin@labeco.ma', crypt('labeco', gen_salt('bf', 10)), 'Yassine', 'Benali',
          '+212 5 37 00 11 22', 'Hub Opérations Casablanca', 'admin', now())
  RETURNING id
), lab AS (
  INSERT INTO organization (name, slug, ice, laboratory_type, status, credit_limit,
                            payment_terms_days, account_manager_id)
  SELECT 'Laboratoire Al Madina Analyses', 'laboratoire-al-madina-analyses', '001842697000054',
         'Laboratoire d''analyses médicales', 'active', 250000, 30, staff.id
  FROM staff
  RETURNING id
), site AS (
  INSERT INTO organization_site (organization_id, label, contact_name, phone, address_line1,
                                 city, postal_code, is_default_delivery, is_default_billing)
  SELECT lab.id, 'Siège', 'Salma El Amrani', '+212 6 61 24 88 10',
         '12, rue Ibn Battouta, Maârif', 'Casablanca', '20330', true, true
  FROM lab
)
INSERT INTO app_user (email, password_hash, first_name, last_name, phone, job_title,
                      role, organization_id, org_role, email_verified_at)
SELECT 'client@labeco.ma', crypt('labeco', gen_salt('bf', 10)), 'Salma', 'El Amrani',
       '+212 6 61 24 88 10', 'Responsable achats', 'client', lab.id, 'proprietaire', now()
FROM lab;
