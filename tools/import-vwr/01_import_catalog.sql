-- =============================================================================
-- Import VWR — étape 1/3 : catalog-service (labeco_catalog)
--
-- Charge les fichiers de transit produits par prepare_vwr.py, puis les
-- transforme en lignes normalisées. Tout est idempotent : source_code et
-- vwr_family_id servent de clés naturelles, un ré-import ne duplique rien.
-- =============================================================================

\set ON_ERROR_STOP on

BEGIN;

CREATE INDEX stg_catalog_family_idx ON stg_catalog (vwr_family);
CREATE INDEX stg_catalog_source_idx ON stg_catalog (source_code);

-- --- 1. Rubriques (niveau 1) : les 8 divisions de l'accueil ------------------
INSERT INTO category (slug, name, level, path, icon, position)
SELECT slug, name, 1, 'produits.' || slug, NULLIF(icon, ''),
       row_number() OVER (ORDER BY slug)
FROM stg_category
WHERE level = 1
ON CONFLICT (slug) DO NOTHING;

-- --- 2. Catégories (niveau 2) ------------------------------------------------
INSERT INTO category (parent_id, slug, name, level, path, vwr_category_id, position)
SELECT p.id, s.slug, s.name, 2, p.path || '.' || s.slug, s.vwr_id,
       row_number() OVER (ORDER BY s.slug)
FROM stg_category s
JOIN category p ON p.slug = s.parent_slug
WHERE s.level = 2
ON CONFLICT (slug) DO NOTHING;

-- --- 3. Marques --------------------------------------------------------------
-- DISTINCT ON sur le slug : deux libellés fournisseurs peuvent se réduire au
-- même slug, et brand.slug est unique.
INSERT INTO brand (slug, name)
SELECT DISTINCT ON (brand_slug) brand_slug, brand_name
FROM stg_catalog
WHERE brand_slug <> ''
ORDER BY brand_slug, brand_name
ON CONFLICT (slug) DO NOTHING;

-- --- 4. Médias ---------------------------------------------------------------
-- Une image par famille. storage_key reste le chemin relatif de l'export ;
-- media-service sert le dossier donnees_vwr/images.
INSERT INTO media (storage_key, mime_type, alt)
SELECT DISTINCT ON (image_path) image_path, 'image/jpeg', product_name
FROM stg_catalog
WHERE image_path <> ''
ORDER BY image_path, product_name
ON CONFLICT (storage_key) DO NOTHING;

-- --- 5. Produits = familles VWR ---------------------------------------------
INSERT INTO product (slug, name, short_name, category_id, brand_id, primary_media_id,
                     description, keywords, specs, certifications_raw, vwr_family_id, cas)
SELECT DISTINCT ON (s.vwr_family)
       s.product_slug,
       s.product_name,
       s.short_name,
       c.id,
       b.id,
       m.id,
       NULLIF(s.description, ''),
       COALESCE(string_to_array(NULLIF(s.keywords, ''), ' '), '{}'),
       COALESCE(NULLIF(s.specs, '')::jsonb, '[]'::jsonb),
       NULLIF(s.certifications, ''),
       s.vwr_family,
       NULLIF(s.cas, '')
FROM stg_catalog s
JOIN category c        ON c.vwr_category_id = s.vwr_category
LEFT JOIN brand b      ON b.slug = NULLIF(s.brand_slug, '')
LEFT JOIN media m      ON m.storage_key = NULLIF(s.image_path, '')
ORDER BY s.vwr_family, COALESCE(NULLIF(s.position, '')::int, 9999)
ON CONFLICT (slug) DO NOTHING;

-- --- 6. Variantes = articles VWR --------------------------------------------
INSERT INTO variant (product_id, ref, sku, supplier_ref, designation,
                     packaging, position, source_code)
SELECT p.id,
       s.ref,
       NULLIF(s.sku, ''),
       NULLIF(s.supplier_ref, ''),
       NULLIF(s.designation, ''),
       s.packaging,
       COALESCE(NULLIF(s.position, '')::int, 0),
       s.source_code
FROM stg_catalog s
JOIN product p ON p.vwr_family_id = s.vwr_family
ON CONFLICT (ref) DO NOTHING;

-- --- 7. Mentions de danger déduites du texte --------------------------------
INSERT INTO product_hazard (product_id, hazard)
SELECT DISTINCT p.id, trim(h)::hazard_class
FROM stg_catalog s
JOIN product p ON p.vwr_family_id = s.vwr_family
CROSS JOIN LATERAL unnest(string_to_array(s.hazards, ',')) AS h
WHERE s.hazards <> '' AND trim(h) <> ''
ON CONFLICT DO NOTHING;

-- --- 8. Traçabilité de l'import ---------------------------------------------
INSERT INTO import_batch (source, file_name, finished_at, rows_total, rows_created)
SELECT 'VWR', 'catalogue_vwr.csv', now(), count(*), (SELECT count(*) FROM variant)
FROM stg_catalog;

COMMIT;


\echo '--- resultat ---'
SELECT 'categories' AS table, count(*) FROM category
UNION ALL SELECT 'marques',   count(*) FROM brand
UNION ALL SELECT 'medias',    count(*) FROM media
UNION ALL SELECT 'produits',  count(*) FROM product
UNION ALL SELECT 'variantes', count(*) FROM variant
UNION ALL SELECT 'dangers',   count(*) FROM product_hazard;
