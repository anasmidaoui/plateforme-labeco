-- Import VWR — enrichissement d'un catalogue DÉJÀ importé (labeco_catalog)
--
-- 01_import_catalog.sql n'écrase pas les produits existants (ON CONFLICT DO
-- NOTHING). Ce script reporte sur eux les attributs ajoutés après coup à
-- l'import — aujourd'hui le numéro CAS — sans rien toucher d'autre.
-- Prérequis : stg_catalog chargée (étape 1 du README, sans 01_import_catalog).

\set ON_ERROR_STOP on

UPDATE product p
SET cas = s.cas, updated_at = now()   -- le trigger recalcule search_vector
FROM (SELECT DISTINCT ON (vwr_family) vwr_family, cas
      FROM stg_catalog
      WHERE NULLIF(cas, '') IS NOT NULL
      ORDER BY vwr_family) s
WHERE p.vwr_family_id = s.vwr_family
  AND p.cas IS DISTINCT FROM s.cas;
