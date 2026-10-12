-- =============================================================================
-- order-service — schema initial
--
-- Decoupe du schema consolide (db/reference). Les colonnes suffixees _id qui
-- pointent vers un AUTRE service sont de simples bigint, sans contrainte de
-- cle etrangere : les bases sont separees.
-- =============================================================================

CREATE TYPE order_status AS ENUM (
  'en-attente', 'validee', 'en-preparation', 'expediee', 'livree', 'annulee');
CREATE TYPE payment_method AS ENUM (
  'virement', 'bon-de-commande', 'carte', 'compte-30j');

CREATE TABLE "order" (
  id                    bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  reference             text NOT NULL UNIQUE,
  organization_id       bigint NOT NULL,   -- identity-service, sans FK
  placed_by_user_id     bigint,            -- identity-service, sans FK
  quote_id              bigint,            -- quote-service, sans FK
  status                order_status NOT NULL DEFAULT 'en-attente',
  payment_method        payment_method NOT NULL,
  purchase_order_number text,
  currency              char(3) NOT NULL DEFAULT 'MAD',
  delivery_contact      text NOT NULL,
  delivery_phone        text,
  delivery_address      text NOT NULL,
  delivery_city         text NOT NULL,
  delivery_postal_code  text,
  delivery_notes        text,
  billing_company       text NOT NULL,
  billing_ice           text,
  billing_address       text NOT NULL,
  billing_city          text NOT NULL,
  subtotal_ht           numeric(12,2) NOT NULL DEFAULT 0,
  volume_discount_ht    numeric(12,2) NOT NULL DEFAULT 0,
  shipping_ht           numeric(12,2) NOT NULL DEFAULT 0,
  total_ht              numeric(12,2) NOT NULL DEFAULT 0,
  vat_amount            numeric(12,2) NOT NULL DEFAULT 0,
  total_ttc             numeric(12,2) NOT NULL DEFAULT 0,
  carrier               text,
  tracking_number       text,
  expected_delivery_at  date,
  shipped_at            timestamptz,
  delivered_at          timestamptz,
  placed_at             timestamptz NOT NULL DEFAULT now(),
  created_at            timestamptz NOT NULL DEFAULT now(),
  updated_at            timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX order_org_idx    ON "order" (organization_id, placed_at DESC);
CREATE INDEX order_status_idx ON "order" (status);

CREATE TABLE order_line (
  id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id           bigint NOT NULL REFERENCES "order"(id) ON DELETE CASCADE,
  variant_id         bigint,   -- catalog-service, sans FK
  lot_id             bigint,   -- catalog-service, sans FK
  ref_snapshot       text NOT NULL,
  name_snapshot      text NOT NULL,
  packaging_snapshot text,
  quantity           integer NOT NULL CHECK (quantity > 0),
  unit_price_ht      numeric(12,2) NOT NULL CHECK (unit_price_ht >= 0),
  discount_pct       numeric(5,2) NOT NULL DEFAULT 0,
  tax_rate           numeric(5,4) NOT NULL,
  line_total_ht      numeric(12,2) NOT NULL,
  position           integer NOT NULL DEFAULT 0
);
CREATE INDEX order_line_order_idx ON order_line (order_id);

CREATE TABLE order_status_history (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id    bigint NOT NULL REFERENCES "order"(id) ON DELETE CASCADE,
  from_status order_status,
  to_status   order_status NOT NULL,
  changed_by  bigint,   -- identity-service, sans FK
  note        text,
  changed_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX order_status_history_idx ON order_status_history (order_id, changed_at DESC);
