-- =============================================================================
-- LabEco Maroc — 06. Vues de présentation
--
-- Le schéma est normalisé (produit / variante / prix / stock séparés) ; le front
-- attend un objet Product plat. Ces vues font la jonction : l'API les lit
-- directement au lieu d'assembler six jointures dans le code applicatif.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- Prix courant effectif d'une variante pour une liste de prix donnée.
-- Retombe sur la liste publique quand le compte n'a pas de tarif négocié.
-- -----------------------------------------------------------------------------
CREATE FUNCTION current_price(p_variant_id bigint, p_price_list_id bigint DEFAULT NULL)
RETURNS numeric
LANGUAGE sql STABLE AS $fn$
  SELECT pr.amount_ht
  FROM price pr
  JOIN price_list pl ON pl.id = pr.price_list_id
  WHERE pr.variant_id = p_variant_id
    AND pr.valid_to IS NULL
    AND (pl.id = p_price_list_id OR pl.is_default)
  ORDER BY (pl.id = p_price_list_id) DESC   -- le tarif négocié prime
  LIMIT 1;
$fn$;

-- -----------------------------------------------------------------------------
-- Barème dégressif applicable à une variante, sous la forme attendue par
-- PriceTier[] du front : { minQty, unitPrice }.
-- -----------------------------------------------------------------------------
CREATE FUNCTION price_tiers(p_variant_id bigint, p_price_list_id bigint DEFAULT NULL)
RETURNS jsonb
LANGUAGE sql STABLE AS $fn$
  SELECT COALESCE(
    jsonb_agg(
      jsonb_build_object(
        'minQty', t.min_qty,
        'unitPrice', round(current_price(p_variant_id, p_price_list_id)
                           * (1 - t.discount_pct / 100), 2)
      ) ORDER BY t.min_qty
    ), '[]'::jsonb)
  FROM variant v
  JOIN discount_scale s
    ON s.id = COALESCE(v.discount_scale_id, (SELECT id FROM discount_scale WHERE is_default))
  JOIN discount_scale_tier t ON t.scale_id = s.id
  WHERE v.id = p_variant_id;
$fn$;

-- -----------------------------------------------------------------------------
-- Vue catalogue : une ligne par VARIANTE, enrichie de sa famille.
-- Correspond champ pour champ à l'interface Product de catalog.ts.
-- -----------------------------------------------------------------------------
CREATE VIEW v_product_card AS
SELECT
  v.id::text                       AS id,
  v.ref                            AS ref,
  p.slug                           AS slug,
  p.name                           AS name,
  p.short_name                     AS "shortName",
  COALESCE(b.name, '')             AS brand,
  c.slug                           AS "categoryId",
  c.name                           AS "subCategory",
  p.cas, p.formula, p.purity,
  p.molar_mass                     AS "molarMass",
  v.packaging, v.unit,
  current_price(v.id)              AS price,
  price_tiers(v.id)                AS "priceTiers",
  av.stock_status                  AS "stockStatus",
  av.qty_available                 AS "stockQty",
  COALESCE(av.lead_time, '48h')    AS "leadTime",
  p.rating,
  p.review_count                   AS "reviewCount",
  m.storage_key                    AS image,
  COALESCE(m.alt, p.name)          AS "imageAlt",
  p.highlights,
  p.specs,
  p.description,
  p.keywords,
  p.cold_chain                     AS "coldChain",
  p.is_new                         AS "isNew",
  p.is_promo                       AS "isPromo",
  COALESCE(
    (SELECT array_agg(ph.hazard ORDER BY ph.hazard)
     FROM product_hazard ph WHERE ph.product_id = p.id),
    '{}'::hazard_class[]
  )                                AS hazards,
  p.id                             AS product_id,
  p.search_vector
FROM variant v
JOIN product p            ON p.id = v.product_id AND p.is_active
JOIN category c           ON c.id = p.category_id
LEFT JOIN brand b         ON b.id = p.brand_id
LEFT JOIN media m         ON m.id = p.primary_media_id
LEFT JOIN variant_availability av ON av.variant_id = v.id
WHERE v.is_active;

-- -----------------------------------------------------------------------------
-- Facettes du catalogue. Le front affiche des compteurs par division, par
-- marque et par classe de danger : autant les calculer en base.
-- -----------------------------------------------------------------------------
CREATE VIEW v_catalog_facets AS
SELECT
  c.id            AS category_id,
  c.slug          AS category_slug,
  c.name          AS category_name,
  b.id            AS brand_id,
  b.name          AS brand_name,
  av.stock_status,
  COUNT(*)        AS variant_count,
  MIN(current_price(v.id)) AS min_price,
  MAX(current_price(v.id)) AS max_price
FROM variant v
JOIN product p  ON p.id = v.product_id AND p.is_active
JOIN category c ON c.id = p.category_id
LEFT JOIN brand b ON b.id = p.brand_id
LEFT JOIN variant_availability av ON av.variant_id = v.id
WHERE v.is_active
GROUP BY GROUPING SETS (
  (c.id, c.slug, c.name),
  (b.id, b.name),
  (av.stock_status)
);

-- -----------------------------------------------------------------------------
-- Encours consommé d'un compte : somme des commandes non soldées.
-- Recalculé, jamais stocké — un compteur dénormalisé finit toujours par
-- diverger de la réalité comptable.
-- -----------------------------------------------------------------------------
CREATE VIEW v_organization_credit AS
SELECT
  o.id AS organization_id,
  o.credit_limit,
  COALESCE(SUM(i.total_ttc) FILTER (WHERE i.status IN ('emise', 'en-retard')), 0)
    AS credit_used,
  o.credit_limit
    - COALESCE(SUM(i.total_ttc) FILTER (WHERE i.status IN ('emise', 'en-retard')), 0)
    AS credit_available
FROM organization o
LEFT JOIN "order" ord ON ord.organization_id = o.id
LEFT JOIN invoice i   ON i.order_id = ord.id
GROUP BY o.id, o.credit_limit;

-- -----------------------------------------------------------------------------
-- Alertes de réapprovisionnement — bloc « Stocks à surveiller » de la console
-- -----------------------------------------------------------------------------
CREATE VIEW v_stock_alerts AS
SELECT
  v.id AS variant_id, v.ref, p.name, w.code AS warehouse_code,
  s.qty_available, s.low_stock_threshold, s.restock_eta
FROM stock s
JOIN variant v   ON v.id = s.variant_id
JOIN product p   ON p.id = v.product_id
JOIN warehouse w ON w.id = s.warehouse_id
WHERE v.is_active AND s.qty_available <= s.low_stock_threshold
ORDER BY s.qty_available ASC;
