-- =============================================================================
-- LabEco Maroc — 03. Prix, taxes, barèmes dégressifs et stock
--
-- Règle absolue : tous les montants sont en NUMERIC. Jamais de float pour de
-- l'argent — 0,1 + 0,2 ne vaut pas 0,3 en binaire et les totaux dérivent.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- TVA — 20 % au Maroc. Table plutôt que constante : les taux changent, et
-- certains produits de santé relèvent de taux réduits.
-- -----------------------------------------------------------------------------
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

ALTER TABLE variant
  ADD CONSTRAINT variant_tax_rate_fk
  FOREIGN KEY (tax_rate_id) REFERENCES tax_rate(id) ON DELETE RESTRICT;

-- -----------------------------------------------------------------------------
-- Barèmes dégressifs. Le front applique aujourd'hui 1/5/10/25 unités pour
-- 0/-4/-9/-14 %. En table, le commerce peut créer des barèmes par gamme sans
-- redéploiement, et un produit peut en porter un spécifique.
-- -----------------------------------------------------------------------------
CREATE TABLE discount_scale (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code       text NOT NULL UNIQUE,
  name       text NOT NULL,
  is_default boolean NOT NULL DEFAULT false
);
CREATE UNIQUE INDEX discount_scale_default_idx
  ON discount_scale (is_default) WHERE is_default;

CREATE TABLE discount_scale_tier (
  scale_id     bigint NOT NULL REFERENCES discount_scale(id) ON DELETE CASCADE,
  min_qty      integer NOT NULL CHECK (min_qty >= 1),
  discount_pct numeric(5,2) NOT NULL CHECK (discount_pct >= 0 AND discount_pct < 100),
  PRIMARY KEY (scale_id, min_qty)
);

ALTER TABLE variant
  ADD CONSTRAINT variant_discount_scale_fk
  FOREIGN KEY (discount_scale_id) REFERENCES discount_scale(id) ON DELETE SET NULL;

INSERT INTO discount_scale (code, name, is_default)
VALUES ('STANDARD_B2B', 'Barème dégressif standard B2B', true);

INSERT INTO discount_scale_tier (scale_id, min_qty, discount_pct)
SELECT id, t.min_qty, t.pct
FROM discount_scale s,
     (VALUES (1, 0.00), (5, 4.00), (10, 9.00), (25, 14.00)) AS t(min_qty, pct)
WHERE s.code = 'STANDARD_B2B';

-- -----------------------------------------------------------------------------
-- Listes de prix. Une liste par défaut publique, plus autant de listes
-- négociées que de grands comptes — c'est le cœur du B2B : deux laboratoires
-- ne voient pas le même prix.
-- -----------------------------------------------------------------------------
CREATE TABLE price_list (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code            text NOT NULL UNIQUE,
  name            text NOT NULL,
  currency        char(3) NOT NULL DEFAULT 'MAD',
  organization_id bigint,        -- FK posée en 04 ; NULL = liste publique
  is_default      boolean NOT NULL DEFAULT false,
  valid_from      date NOT NULL DEFAULT CURRENT_DATE,
  valid_to        date,
  created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE UNIQUE INDEX price_list_default_idx ON price_list (is_default) WHERE is_default;

INSERT INTO price_list (code, name, currency, is_default)
VALUES ('PUBLIC_MAD', 'Tarif public LabEco Maroc', 'MAD', true);

-- Prix historisés : on n'écrase jamais un prix, on clôt l'ancien et on en
-- ouvre un nouveau. Indispensable pour rejouer une facture passée.
CREATE TABLE price (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  price_list_id bigint NOT NULL REFERENCES price_list(id) ON DELETE CASCADE,
  variant_id    bigint NOT NULL REFERENCES variant(id) ON DELETE CASCADE,
  amount_ht     numeric(12,2) NOT NULL CHECK (amount_ht >= 0),
  valid_from    timestamptz NOT NULL DEFAULT now(),
  valid_to      timestamptz,
  CHECK (valid_to IS NULL OR valid_to > valid_from)
);
-- Un seul prix courant par (liste, variante)
CREATE UNIQUE INDEX price_current_idx
  ON price (price_list_id, variant_id) WHERE valid_to IS NULL;
CREATE INDEX price_variant_idx ON price (variant_id);

-- -----------------------------------------------------------------------------
-- Change. L'export VWR est en EUR à 100 %, le site vend en DH : on conserve le
-- prix source et le taux appliqué pour pouvoir justifier chaque tarif.
-- -----------------------------------------------------------------------------
CREATE TABLE fx_rate (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  base_currency char(3) NOT NULL,
  quote_currency char(3) NOT NULL,
  rate          numeric(14,6) NOT NULL CHECK (rate > 0),
  as_of         date NOT NULL,
  source        text,
  UNIQUE (base_currency, quote_currency, as_of)
);

CREATE TABLE variant_import_price (
  variant_id     bigint PRIMARY KEY REFERENCES variant(id) ON DELETE CASCADE,
  source_amount  numeric(12,2) NOT NULL,
  source_currency char(3) NOT NULL,
  fx_rate_id     bigint REFERENCES fx_rate(id) ON DELETE SET NULL,
  margin_pct     numeric(5,2) NOT NULL DEFAULT 0,
  imported_at    timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- Entrepôts et stock. Le site annonce Casablanca et Tanger : le stock est donc
-- par site, pas global.
-- -----------------------------------------------------------------------------
CREATE TABLE warehouse (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code       text NOT NULL UNIQUE,
  name       text NOT NULL,
  city       text NOT NULL,
  is_active  boolean NOT NULL DEFAULT true
);

INSERT INTO warehouse (code, name, city) VALUES
  ('CASA', 'Dépôt central Casablanca (Tit Mellil)', 'Casablanca'),
  ('TNG',  'Dépôt régional Tanger',                 'Tanger');

CREATE TABLE stock (
  variant_id          bigint NOT NULL REFERENCES variant(id) ON DELETE CASCADE,
  warehouse_id        bigint NOT NULL REFERENCES warehouse(id) ON DELETE CASCADE,
  qty_on_hand         integer NOT NULL DEFAULT 0 CHECK (qty_on_hand >= 0),
  qty_reserved        integer NOT NULL DEFAULT 0 CHECK (qty_reserved >= 0),
  -- Le disponible est calculé par la base : impossible de le désynchroniser.
  qty_available       integer GENERATED ALWAYS AS (qty_on_hand - qty_reserved) STORED,
  low_stock_threshold integer NOT NULL DEFAULT 5,
  restock_eta         date,
  lead_time_label     text NOT NULL DEFAULT '48h',
  updated_at          timestamptz NOT NULL DEFAULT now(),
  PRIMARY KEY (variant_id, warehouse_id),
  CHECK (qty_reserved <= qty_on_hand)
);
CREATE INDEX stock_available_idx
  ON stock (variant_id) WHERE qty_on_hand - qty_reserved > 0;

-- -----------------------------------------------------------------------------
-- Frais de port — franco au-delà de 3 000 DH HT, sinon 180 DH.
-- En table pour que le commerce ajuste le seuil sans livrer du code.
-- -----------------------------------------------------------------------------
CREATE TABLE shipping_rule (
  id                 bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code               text NOT NULL UNIQUE,
  name               text NOT NULL,
  currency           char(3) NOT NULL DEFAULT 'MAD',
  free_threshold_ht  numeric(12,2) NOT NULL,
  flat_fee_ht        numeric(12,2) NOT NULL,
  city               text,        -- NULL = règle nationale
  is_active          boolean NOT NULL DEFAULT true,
  valid_from         date NOT NULL DEFAULT CURRENT_DATE,
  valid_to           date
);

INSERT INTO shipping_rule (code, name, free_threshold_ht, flat_fee_ht)
VALUES ('NATIONAL', 'Livraison nationale standard', 3000.00, 180.00);

-- -----------------------------------------------------------------------------
-- Vue de disponibilité : traduit le stock physique en pastille d'affichage,
-- avec exactement les 4 valeurs attendues par le front (StockStatus).
-- -----------------------------------------------------------------------------
CREATE VIEW variant_availability AS
SELECT
  v.id AS variant_id,
  COALESCE(SUM(s.qty_available), 0)::integer AS qty_available,
  MIN(s.lead_time_label)                     AS lead_time,
  MIN(s.restock_eta)                         AS restock_eta,
  CASE
    WHEN v.is_discontinued                            THEN 'out-of-stock'
    WHEN COALESCE(SUM(s.qty_available), 0) = 0
     AND MIN(s.restock_eta) IS NOT NULL               THEN 'on-order'
    WHEN COALESCE(SUM(s.qty_available), 0) = 0        THEN 'out-of-stock'
    WHEN SUM(s.qty_available) <= MAX(s.low_stock_threshold) THEN 'low-stock'
    ELSE 'in-stock'
  END::stock_status AS stock_status
FROM variant v
LEFT JOIN stock s ON s.variant_id = v.id
GROUP BY v.id, v.is_discontinued;

-- Nombre de produits par catégorie (Category.productCount côté front).
-- Vue matérialisée : recalculée à l'import, pas à chaque affichage d'accueil.
CREATE MATERIALIZED VIEW category_product_count AS
SELECT c.id AS category_id, COUNT(DISTINCT p.id) AS product_count
FROM category c
LEFT JOIN product p ON p.category_id = c.id AND p.is_active
GROUP BY c.id;
CREATE UNIQUE INDEX category_product_count_idx
  ON category_product_count (category_id);
