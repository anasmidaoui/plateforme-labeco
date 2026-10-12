-- =============================================================================
-- Import VWR — étape 3/3 : inventory-service (labeco_inventory)
--
-- HYPOTHÈSE ASSUMÉE — LE STOCK EST AMORCÉ, PAS IMPORTÉ
--   L'export VWR marque 27 016 articles sur 31 031 (87 %) en « outOfStock ».
--   Reprendre ce signal tel quel donnerait un catalogue vide et inutilisable.
--
--   On amorce donc les articles disponibles avec une quantité déterministe
--   calculée par prepare_vwr.py (fonction seeded_qty, dérivée d'un hachage de
--   la référence, entre 3 et 120). Ce n'est PAS une donnée métier : le stock
--   réel viendra des approvisionnements. Les articles indisponibles restent
--   à zéro avec une date de réapprovisionnement.
-- =============================================================================

\set ON_ERROR_STOP on

BEGIN;

INSERT INTO stock (variant_id, warehouse_id, qty_on_hand, qty_reserved,
                   low_stock_threshold, restock_eta, lead_time_label)
SELECT m.variant_id,
       w.id,
       CASE WHEN m.stock_flag = 'inStock' THEN m.seed_qty ELSE 0 END,
       0,
       5,
       CASE WHEN m.stock_flag = 'inStock' THEN NULL
            ELSE CURRENT_DATE + ((m.seed_qty % 21) + 7) END,
       CASE WHEN m.stock_flag = 'inStock' THEN '48h' ELSE '5-7 j' END
FROM stg_variant_map m
CROSS JOIN (SELECT id FROM warehouse WHERE code = 'CASA') w
ON CONFLICT (variant_id, warehouse_id) DO UPDATE
  SET qty_on_hand = EXCLUDED.qty_on_hand,
      restock_eta = EXCLUDED.restock_eta,
      updated_at  = now();

COMMIT;

\echo '--- resultat inventaire ---'
SELECT 'lignes de stock'      AS mesure, count(*)::text AS valeur FROM stock
UNION ALL SELECT 'articles disponibles', (SELECT count(*)::text FROM stock WHERE qty_available > 0)
UNION ALL SELECT 'sous le seuil bas',    (SELECT count(*)::text FROM stock
                                          WHERE qty_available > 0 AND qty_available <= low_stock_threshold)
UNION ALL SELECT 'en rupture',           (SELECT count(*)::text FROM stock WHERE qty_available = 0)
UNION ALL SELECT 'unites totales',       (SELECT sum(qty_on_hand)::text FROM stock);
