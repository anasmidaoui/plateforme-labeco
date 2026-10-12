-- =============================================================================
-- LabEco Maroc — 04. Identité et comptes B2B
--
-- Correction par rapport au modèle actuel (src/app/core/models/user.ts) :
-- company, ice, creditLimit et accountManager y sont portés par l'UTILISATEUR.
-- En B2B c'est le COMPTE LABORATOIRE qui les porte : plusieurs acheteurs d'un
-- même CHU partagent une seule raison sociale, un seul ICE et un seul encours.
-- Les laisser sur l'utilisateur donnerait N encours pour un seul client, et
-- l'espace client parle déjà d'équipe et de sites multiples.
-- =============================================================================

CREATE TABLE organization (
  id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  name               text NOT NULL,
  slug               text NOT NULL UNIQUE,
  ice                text UNIQUE,     -- Identifiant Commun de l'Entreprise
  rc                 text,            -- Registre de commerce
  if_fiscal          text,            -- Identifiant fiscal
  patente            text,
  laboratory_type    text,            -- CHU, université, industrie, privé...

  status             organization_status NOT NULL DEFAULT 'en-validation',

  -- Encours : plafond accordé et consommé, en devise de la liste de prix
  credit_limit       numeric(12,2) NOT NULL DEFAULT 0 CHECK (credit_limit >= 0),
  credit_used        numeric(12,2) NOT NULL DEFAULT 0 CHECK (credit_used >= 0),
  payment_terms_days smallint NOT NULL DEFAULT 0,

  price_list_id      bigint REFERENCES price_list(id) ON DELETE SET NULL,
  account_manager_id bigint,          -- FK posée plus bas (app_user)

  created_at         timestamptz NOT NULL DEFAULT now(),
  updated_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX organization_status_idx ON organization (status);

CREATE TRIGGER organization_touch BEFORE UPDATE ON organization
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

ALTER TABLE price_list
  ADD CONSTRAINT price_list_organization_fk
  FOREIGN KEY (organization_id) REFERENCES organization(id) ON DELETE CASCADE;

-- -----------------------------------------------------------------------------
-- Sites du compte : adresses de livraison et de facturation.
-- Le portail multi-centres annoncé en pied de page repose dessus.
-- -----------------------------------------------------------------------------
CREATE TABLE organization_site (
  id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  organization_id     bigint NOT NULL REFERENCES organization(id) ON DELETE CASCADE,
  label               text NOT NULL,          -- « Laboratoire central — 3e étage »
  contact_name        text,
  phone               text,
  address_line1       text NOT NULL,
  address_line2       text,
  city                text NOT NULL,
  postal_code         text,
  country             char(2) NOT NULL DEFAULT 'MA',
  is_default_delivery boolean NOT NULL DEFAULT false,
  is_default_billing  boolean NOT NULL DEFAULT false,
  is_active           boolean NOT NULL DEFAULT true,
  created_at          timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX organization_site_org_idx ON organization_site (organization_id);
CREATE UNIQUE INDEX organization_site_default_delivery_idx
  ON organization_site (organization_id) WHERE is_default_delivery;
CREATE UNIQUE INDEX organization_site_default_billing_idx
  ON organization_site (organization_id) WHERE is_default_billing;

-- -----------------------------------------------------------------------------
-- Utilisateurs. citext : « Admin@LabEco.ma » et « admin@labeco.ma » sont le
-- même compte, sans avoir à normaliser dans le code applicatif.
-- -----------------------------------------------------------------------------
CREATE TABLE app_user (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id       uuid NOT NULL UNIQUE DEFAULT gen_random_uuid(),
  email           citext NOT NULL UNIQUE,
  password_hash   text NOT NULL,          -- argon2id / bcrypt, jamais en clair
  first_name      text NOT NULL,
  last_name       text NOT NULL,
  phone           text,
  job_title       text,

  role            user_role NOT NULL DEFAULT 'client',   -- rôle plateforme
  organization_id bigint REFERENCES organization(id) ON DELETE SET NULL,
  org_role        org_role,                              -- rôle dans le compte

  is_active       boolean NOT NULL DEFAULT true,
  email_verified_at timestamptz,
  last_login_at   timestamptz,
  failed_attempts smallint NOT NULL DEFAULT 0,
  locked_until    timestamptz,

  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now(),

  -- Un client appartient forcément à un compte laboratoire ; un admin LabEco
  -- n'en a pas.
  CONSTRAINT app_user_org_consistency CHECK (
    (role = 'client' AND organization_id IS NOT NULL AND org_role IS NOT NULL)
    OR (role = 'admin' AND organization_id IS NULL)
  )
);
CREATE INDEX app_user_org_idx ON app_user (organization_id);

CREATE TRIGGER app_user_touch BEFORE UPDATE ON app_user
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

ALTER TABLE organization
  ADD CONSTRAINT organization_account_manager_fk
  FOREIGN KEY (account_manager_id) REFERENCES app_user(id) ON DELETE SET NULL;

ALTER TABLE review
  ADD CONSTRAINT review_organization_fk
    FOREIGN KEY (organization_id) REFERENCES organization(id) ON DELETE SET NULL,
  ADD CONSTRAINT review_user_fk
    FOREIGN KEY (user_id) REFERENCES app_user(id) ON DELETE SET NULL;

-- -----------------------------------------------------------------------------
-- Sessions : on stocke le HACHAGE du jeton de rafraîchissement, jamais le
-- jeton. Une fuite de la base ne permet alors pas d'usurper une session.
-- -----------------------------------------------------------------------------
CREATE TABLE refresh_token (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id     bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  token_hash  text NOT NULL UNIQUE,
  issued_at   timestamptz NOT NULL DEFAULT now(),
  expires_at  timestamptz NOT NULL,
  revoked_at  timestamptz,
  user_agent  text,
  ip_address  inet
);
CREATE INDEX refresh_token_user_idx ON refresh_token (user_id)
  WHERE revoked_at IS NULL;

CREATE TABLE password_reset_token (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id    bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  token_hash text NOT NULL UNIQUE,
  expires_at timestamptz NOT NULL,
  used_at    timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- Listes favorites — le pictogramme signet de l'en-tête affiche un compteur
-- -----------------------------------------------------------------------------
CREATE TABLE favorite_list (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  organization_id bigint NOT NULL REFERENCES organization(id) ON DELETE CASCADE,
  user_id         bigint REFERENCES app_user(id) ON DELETE SET NULL,
  name            text NOT NULL DEFAULT 'Mes favoris',
  is_shared       boolean NOT NULL DEFAULT false,  -- visible par toute l'équipe
  created_at      timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE favorite_item (
  list_id    bigint NOT NULL REFERENCES favorite_list(id) ON DELETE CASCADE,
  variant_id bigint NOT NULL REFERENCES variant(id) ON DELETE CASCADE,
  note       text,
  added_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (list_id, variant_id)
);
