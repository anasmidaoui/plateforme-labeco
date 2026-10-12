-- =============================================================================
-- identity-service — schema initial
--
-- Decoupe du schema consolide (db/reference). Les colonnes suffixees _id qui
-- pointent vers un AUTRE service sont de simples bigint, sans contrainte de
-- cle etrangere : les bases sont separees.
-- =============================================================================

CREATE TYPE user_role AS ENUM ('client', 'admin');
CREATE TYPE org_role AS ENUM ('proprietaire', 'acheteur', 'approbateur', 'lecteur');
CREATE TYPE organization_status AS ENUM ('en-validation', 'active', 'suspendue', 'fermee');

CREATE EXTENSION IF NOT EXISTS citext;

CREATE TABLE organization (
  id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  name               text NOT NULL,
  slug               text NOT NULL UNIQUE,
  ice                text UNIQUE,
  rc                 text,
  if_fiscal          text,
  laboratory_type    text,
  status             organization_status NOT NULL DEFAULT 'en-validation',
  credit_limit       numeric(12,2) NOT NULL DEFAULT 0 CHECK (credit_limit >= 0),
  payment_terms_days smallint NOT NULL DEFAULT 0,
  price_list_id      bigint,   -- pricing-service, sans FK
  account_manager_id bigint,
  created_at         timestamptz NOT NULL DEFAULT now(),
  updated_at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX organization_status_idx ON organization (status);

CREATE TABLE organization_site (
  id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  organization_id     bigint NOT NULL REFERENCES organization(id) ON DELETE CASCADE,
  label               text NOT NULL,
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
CREATE UNIQUE INDEX organization_site_delivery_idx
  ON organization_site (organization_id) WHERE is_default_delivery;

CREATE TABLE app_user (
  id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id         uuid NOT NULL UNIQUE DEFAULT gen_random_uuid(),
  email             citext NOT NULL UNIQUE,
  password_hash     text NOT NULL,
  first_name        text NOT NULL,
  last_name         text NOT NULL,
  phone             text,
  job_title         text,
  role              user_role NOT NULL DEFAULT 'client',
  organization_id   bigint REFERENCES organization(id) ON DELETE SET NULL,
  org_role          org_role,
  is_active         boolean NOT NULL DEFAULT true,
  email_verified_at timestamptz,
  last_login_at     timestamptz,
  failed_attempts   smallint NOT NULL DEFAULT 0,
  locked_until      timestamptz,
  created_at        timestamptz NOT NULL DEFAULT now(),
  updated_at        timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT app_user_org_consistency CHECK (
    (role = 'client' AND organization_id IS NOT NULL AND org_role IS NOT NULL)
    OR (role = 'admin' AND organization_id IS NULL)
  )
);
CREATE INDEX app_user_org_idx ON app_user (organization_id);

ALTER TABLE organization
  ADD CONSTRAINT organization_account_manager_fk
  FOREIGN KEY (account_manager_id) REFERENCES app_user(id) ON DELETE SET NULL;

CREATE TABLE refresh_token (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id    bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  token_hash text NOT NULL UNIQUE,
  issued_at  timestamptz NOT NULL DEFAULT now(),
  expires_at timestamptz NOT NULL,
  revoked_at timestamptz,
  user_agent text,
  ip_address inet
);
CREATE INDEX refresh_token_user_idx ON refresh_token (user_id) WHERE revoked_at IS NULL;

CREATE TABLE password_reset_token (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id    bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  token_hash text NOT NULL UNIQUE,
  expires_at timestamptz NOT NULL,
  used_at    timestamptz,
  created_at timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE favorite_list (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  organization_id bigint NOT NULL REFERENCES organization(id) ON DELETE CASCADE,
  user_id         bigint REFERENCES app_user(id) ON DELETE SET NULL,
  name            text NOT NULL DEFAULT 'Mes favoris',
  is_shared       boolean NOT NULL DEFAULT false,
  created_at      timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE favorite_item (
  list_id    bigint NOT NULL REFERENCES favorite_list(id) ON DELETE CASCADE,
  variant_id bigint NOT NULL,   -- catalog-service, sans FK
  note       text,
  added_at   timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (list_id, variant_id)
);
