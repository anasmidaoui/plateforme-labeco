-- =============================================================================
-- inventory-service — schema initial
--
-- Decoupe du schema consolide (db/reference). Les colonnes suffixees _id qui
-- pointent vers un AUTRE service sont de simples bigint, sans contrainte de
-- cle etrangere : les bases sont separees.
-- =============================================================================

CREATE TYPE stock_status AS ENUM ('in-stock', 'low-stock', 'out-of-stock', 'on-order');

CREATE TABLE warehouse (
  id        bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code      text NOT NULL UNIQUE,
  name      text NOT NULL,
  city      text NOT NULL,
  is_active boolean NOT NULL DEFAULT true
);
INSERT INTO warehouse (code, name, city) VALUES
  ('CASA', 'Depot central Casablanca (Tit Mellil)', 'Casablanca'),
  ('TNG',  'Depot regional Tanger',                 'Tanger');

CREATE TABLE stock (
  variant_id          bigint NOT NULL,   -- catalog-service, sans FK
  warehouse_id        bigint NOT NULL REFERENCES warehouse(id) ON DELETE CASCADE,
  qty_on_hand         integer NOT NULL DEFAULT 0 CHECK (qty_on_hand >= 0),
  qty_reserved        integer NOT NULL DEFAULT 0 CHECK (qty_reserved >= 0),
  qty_available       integer GENERATED ALWAYS AS (qty_on_hand - qty_reserved) STORED,
  low_stock_threshold integer NOT NULL DEFAULT 5,
  restock_eta         date,
  lead_time_label     text NOT NULL DEFAULT '48h',
  updated_at          timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (variant_id, warehouse_id),
  CHECK (qty_reserved <= qty_on_hand)
);
CREATE INDEX stock_available_idx ON stock (variant_id)
  WHERE qty_on_hand - qty_reserved > 0;

CREATE TABLE stock_reservation (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id     bigint,            -- order-service, sans FK
  variant_id   bigint NOT NULL,   -- catalog-service, sans FK
  warehouse_id bigint NOT NULL REFERENCES warehouse(id) ON DELETE RESTRICT,
  quantity     integer NOT NULL CHECK (quantity > 0),
  released_at  timestamptz,
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX stock_reservation_open_idx ON stock_reservation (variant_id)
  WHERE released_at IS NULL;
