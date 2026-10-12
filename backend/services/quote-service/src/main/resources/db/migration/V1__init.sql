-- =============================================================================
-- quote-service — schema initial
--
-- Decoupe du schema consolide (db/reference). Les colonnes suffixees _id qui
-- pointent vers un AUTRE service sont de simples bigint, sans contrainte de
-- cle etrangere : les bases sont separees.
-- =============================================================================

CREATE TYPE quote_status AS ENUM (
  'brouillon', 'envoyee', 'en-negociation', 'acceptee', 'expiree');

CREATE EXTENSION IF NOT EXISTS citext;

CREATE TABLE quote (
  id                      bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  reference               text NOT NULL UNIQUE,
  organization_id         bigint,   -- identity-service, sans FK
  requested_by_user_id    bigint,   -- identity-service, sans FK
  assigned_to_user_id     bigint,   -- identity-service, sans FK
  status                  quote_status NOT NULL DEFAULT 'brouillon',
  currency                char(3) NOT NULL DEFAULT 'MAD',
  contact_company         text NOT NULL,
  contact_ice             text,
  contact_name            text NOT NULL,
  contact_email           citext NOT NULL,
  contact_phone           text,
  laboratory_type         text,
  delivery_city           text,
  deadline                date,
  budget_band             text,
  needs_technical_visit   boolean NOT NULL DEFAULT false,
  comment                 text,
  negotiated_discount_pct numeric(5,2) NOT NULL DEFAULT 0
    CHECK (negotiated_discount_pct >= 0 AND negotiated_discount_pct < 100),
  subtotal_ht             numeric(12,2) NOT NULL DEFAULT 0,
  discount_amount_ht      numeric(12,2) NOT NULL DEFAULT 0,
  total_ht                numeric(12,2) NOT NULL DEFAULT 0,
  vat_amount              numeric(12,2) NOT NULL DEFAULT 0,
  total_ttc               numeric(12,2) NOT NULL DEFAULT 0,
  issued_at               timestamptz,
  valid_until             date,
  created_at              timestamptz NOT NULL DEFAULT now(),
  updated_at              timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX quote_org_idx    ON quote (organization_id, created_at DESC);
CREATE INDEX quote_status_idx ON quote (status) WHERE status <> 'expiree';

CREATE TABLE quote_line (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  quote_id      bigint NOT NULL REFERENCES quote(id) ON DELETE CASCADE,
  variant_id    bigint,   -- catalog-service, sans FK ; NULL si reference libre
  ref_snapshot  text NOT NULL,
  name_snapshot text NOT NULL,
  quantity      integer NOT NULL CHECK (quantity > 0),
  unit_price_ht numeric(12,2) NOT NULL DEFAULT 0 CHECK (unit_price_ht >= 0),
  discount_pct  numeric(5,2) NOT NULL DEFAULT 0,
  tax_rate      numeric(5,4) NOT NULL DEFAULT 0.2000,
  line_total_ht numeric(12,2) NOT NULL DEFAULT 0,
  position      integer NOT NULL DEFAULT 0
);
CREATE INDEX quote_line_quote_idx ON quote_line (quote_id);
