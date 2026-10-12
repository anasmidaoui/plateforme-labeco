-- =============================================================================
-- Import VWR — étape 2/3 : pricing-service (labeco_pricing)
--
-- Les identifiants de variantes sont générés par catalog-service et transmis
-- par variant_map.tsv : les deux bases sont séparées, aucune jointure possible.
--
-- HYPOTHÈSES À CONFIRMER
--   Taux EUR -> MAD : 11,00. Valeur de travail, à remplacer par le taux réel
--   du jour. Elle est enregistrée dans fx_rate, donc traçable et rejouable.
--
--   Marge : 0 %. Aucune politique commerciale n'a été définie, le prix de vente
--   est donc le prix VWR converti. variant_import_price.margin_pct est prêt à
--   recevoir la grille réelle.
-- =============================================================================

\set ON_ERROR_STOP on

BEGIN;

INSERT INTO fx_rate (base_currency, quote_currency, rate, as_of, source)
VALUES ('EUR', 'MAD', 11.000000, CURRENT_DATE, 'Taux de travail import VWR')
ON CONFLICT (base_currency, quote_currency, as_of) DO UPDATE SET rate = EXCLUDED.rate;

-- Prix de vente en dirhams, dans la liste tarifaire publique.
-- Les articles sans prix source (prix nul) sont écartés : un article sans
-- tarif n'est pas vendable.
INSERT INTO price (price_list_id, variant_id, amount_ht)
SELECT pl.id,
       m.variant_id,
       round(m.src_price * fx.rate, 2)
FROM stg_variant_map m
CROSS JOIN (SELECT id FROM price_list WHERE is_default) pl
CROSS JOIN (SELECT rate FROM fx_rate
            WHERE base_currency = 'EUR' AND quote_currency = 'MAD'
            ORDER BY as_of DESC LIMIT 1) fx
WHERE m.src_price > 0
ON CONFLICT (price_list_id, variant_id) WHERE valid_to IS NULL DO NOTHING;

-- Traçabilité : montant source, devise, taux appliqué, marge.
INSERT INTO variant_import_price (variant_id, source_amount, source_currency,
                                  fx_rate_id, margin_pct)
SELECT m.variant_id, m.src_price, m.src_currency, fx.id, 0
FROM stg_variant_map m
CROSS JOIN (SELECT id FROM fx_rate
            WHERE base_currency = 'EUR' AND quote_currency = 'MAD'
            ORDER BY as_of DESC LIMIT 1) fx
WHERE m.src_price > 0
ON CONFLICT (variant_id) DO UPDATE
  SET source_amount = EXCLUDED.source_amount,
      fx_rate_id    = EXCLUDED.fx_rate_id,
      imported_at   = now();

COMMIT;

\echo '--- resultat pricing ---'
SELECT 'prix etablis'        AS mesure, count(*)::text AS valeur FROM price
UNION ALL SELECT 'sans prix source', (SELECT count(*)::text FROM stg_variant_map WHERE src_price <= 0)
UNION ALL SELECT 'prix min (DH HT)',  (SELECT min(amount_ht)::text FROM price)
UNION ALL SELECT 'prix median (DH HT)',
  (SELECT round(percentile_cont(0.5) WITHIN GROUP (ORDER BY amount_ht)::numeric, 2)::text FROM price)
UNION ALL SELECT 'prix max (DH HT)',  (SELECT max(amount_ht)::text FROM price);
