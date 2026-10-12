-- =============================================================================
-- pricing-service — schema initial
--
-- Decoupe du schema consolide (db/reference). Les colonnes suffixees _id qui
-- pointent vers un AUTRE service sont de simples bigint, sans contrainte de
-- cle etrangere : les bases sont separees.
-- =============================================================================

CREATE TABLE tax_rate (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code       text NOT NULL UNIQUE,
  label      text NOT NULL,
  rate       numeric(5,4) NOT NULL CHECK (rate >= 0 AND rate < 1),
  is_default boolean NOT NULL DEFAULT false,
  valid_from date NOT NULL DEFAULT CURRENT_DATE,
  valid_to   date
);
CREATE UNIQUE INDEX tax_rate_default_idx ON tax_rate (is_default) WHERE is_default;
INSERT INTO tax_rate (code, label, rate, is_default)
VALUES ('MA_TVA_20', 'TVA Maroc 20 %', 0.2000, true);

CREATE TABLE discount_scale (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code       text NOT NULL UNIQUE,
  name       text NOT NULL,
  is_default boolean NOT NULL DEFAULT false
);
CREATE UNIQUE INDEX discount_scale_default_idx ON discount_scale (is_default) WHERE is_default;

CREATE TABLE discount_scale_tier (
  scale_id     bigint NOT NULL REFERENCES discount_scale(id) ON DELETE CASCADE,
  min_qty      integer NOT NULL CHECK (min_qty >= 1),
  discount_pct numeric(5,2) NOT NULL CHECK (discount_pct >= 0 AND discount_pct < 100),
  PRIMARY KEY (scale_id, min_qty)
);

INSERT INTO discount_scale (code, name, is_default)
VALUES ('STANDARD_B2B', 'Bareme degressif standard B2B', true);
INSERT INTO discount_scale_tier (scale_id, min_qty, discount_pct)
SELECT s.id, t.min_qty, t.pct
FROM discount_scale s,
     (VALUES (1, 0.00), (5, 4.00), (10, 9.00), (25, 14.00)) AS t(min_qty, pct)
WHERE s.code = 'STANDARD_B2B';

CREATE TABLE price_list (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code            text NOT NULL UNIQUE,
  name            text NOT NULL,
  currency        char(3) NOT NULL DEFAULT 'MAD',
  organization_id bigint,   -- identity-service, sans FK
  is_default      boolean NOT NULL DEFAULT false,
  valid_from      date NOT NULL DEFAULT CURRENT_DATE,
  valid_to        date,
  created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX price_list_default_idx ON price_list (is_default) WHERE is_default;
INSERT INTO price_list (code, name, currency, is_default)
VALUES ('PUBLIC_MAD', 'Tarif public LabEco Maroc', 'MAD', true);

CREATE TABLE price (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  price_list_id bigint NOT NULL REFERENCES price_list(id) ON DELETE CASCADE,
  variant_id    bigint NOT NULL,   -- catalog-service, sans FK
  amount_ht     numeric(12,2) NOT NULL CHECK (amount_ht >= 0),
  valid_from    timestamptz NOT NULL DEFAULT now(),
  valid_to      timestamptz,
  CHECK (valid_to IS NULL OR valid_to > valid_from)
);
CREATE UNIQUE INDEX price_current_idx
  ON price (price_list_id, variant_id) WHERE valid_to IS NULL;
CREATE INDEX price_variant_idx ON price (variant_id);

CREATE TABLE fx_rate (
  id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  base_currency  char(3) NOT NULL,
  quote_currency char(3) NOT NULL,
  rate           numeric(14,6) NOT NULL CHECK (rate > 0),
  as_of          date NOT NULL,
  source         text,
  UNIQUE (base_currency, quote_currency, as_of)
);

CREATE TABLE variant_import_price (
  variant_id      bigint PRIMARY KEY,   -- catalog-service, sans FK
  source_amount   numeric(12,2) NOT NULL,
  source_currency char(3) NOT NULL,
  fx_rate_id      bigint REFERENCES fx_rate(id) ON DELETE SET NULL,
  margin_pct      numeric(5,2) NOT NULL DEFAULT 0,
  imported_at     timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE shipping_rule (
  id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code              text NOT NULL UNIQUE,
  name              text NOT NULL,
  currency          char(3) NOT NULL DEFAULT 'MAD',
  free_threshold_ht numeric(12,2) NOT NULL,
  flat_fee_ht       numeric(12,2) NOT NULL,
  city              text,
  is_active         boolean NOT NULL DEFAULT true,
  valid_from        date NOT NULL DEFAULT CURRENT_DATE,
  valid_to          date
);
INSERT INTO shipping_rule (code, name, free_threshold_ht, flat_fee_ht)
VALUES ('NATIONAL', 'Livraison nationale standard', 3000.00, 180.00);
