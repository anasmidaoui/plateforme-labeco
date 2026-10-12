-- Import VWR — étape 1a : tables de transit (labeco_catalog)
-- Chargées ensuite par \copy FROM STDIN, ce qui évite de dépendre du système
-- de fichiers du conteneur PostgreSQL.

\set ON_ERROR_STOP on

DROP TABLE IF EXISTS stg_category;
CREATE TABLE stg_category (
  level       smallint,
  slug        text,
  name        text,
  parent_slug text,
  icon        text,
  vwr_id      text
);

DROP TABLE IF EXISTS stg_catalog;
CREATE TABLE stg_catalog (
  source_code    text,
  ref            text,
  sku            text,
  supplier_ref   text,
  designation    text,
  packaging      text,
  position       text,
  vwr_family     text,
  product_slug   text,
  product_name   text,
  short_name     text,
  description    text,
  certifications text,
  specs          text,
  keywords       text,
  hazards        text,
  brand_name     text,
  brand_slug     text,
  vwr_category   text,
  image_path     text,
  src_price      text,
  src_currency   text,
  stock_flag     text,
  seed_qty       text,
  cas            text
);
