-- Import VWR — étape 2/3 et 3/3 : table de transit stg_variant_map
--
-- À exécuter dans labeco_pricing PUIS dans labeco_inventory, avant
-- 02_import_pricing.sql et 03_import_inventory.sql. Elle reçoit
-- out/variant_map.tsv, exporté de labeco_catalog à l'étape 2 du README :
-- les identifiants de variantes sont générés par catalog-service, les deux
-- autres bases ne peuvent pas les deviner.
--
-- Colonnes dans l'ordre de l'export : id, ref, prix source, devise, état du
-- stock, quantité amorcée.

\set ON_ERROR_STOP on

DROP TABLE IF EXISTS stg_variant_map;
CREATE TABLE stg_variant_map (
  variant_id   bigint,
  ref          text,
  src_price    numeric,
  src_currency text,
  stock_flag   text,
  seed_qty     integer
);
