-- =============================================================================
-- LabEco Maroc — 02. Catalogue
--
-- Décision structurante : les données VWR contiennent 3 870 « familles » pour
-- 31 031 « articles », et les 3 045 images sont nommées par famille. Une famille
-- est donc le PRODUIT (Acétonitrile gradient HPLC) et un article en est une
-- VARIANTE de conditionnement (1 L, 2,5 L, 5 L), avec sa propre référence,
-- son propre prix et son propre stock.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- Marques / fabricants — 219 valeurs distinctes dans l'export VWR
-- -----------------------------------------------------------------------------
CREATE TABLE brand (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  slug          text NOT NULL UNIQUE,
  name          text NOT NULL UNIQUE,
  logo_url      text,
  website       text,
  is_certified  boolean NOT NULL DEFAULT false,
  created_at    timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- Catégories — arborescence VWR (rubrique > catégorie > sous-catégorie).
-- parent_id porte la hiérarchie, path la dénormalise pour filtrer
-- « cette branche et tout ce qu'elle contient » en une seule condition.
-- -----------------------------------------------------------------------------
CREATE TABLE category (
  id               bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  parent_id        bigint REFERENCES category(id) ON DELETE RESTRICT,
  slug             text NOT NULL UNIQUE,
  name             text NOT NULL,
  level            smallint NOT NULL CHECK (level BETWEEN 0 AND 4),
  path             text NOT NULL,
  icon             text,
  description      text,
  bullets          text[] NOT NULL DEFAULT '{}',
  position         integer NOT NULL DEFAULT 0,
  is_active        boolean NOT NULL DEFAULT true,
  vwr_category_id  text,
  created_at       timestamptz NOT NULL DEFAULT now(),
  updated_at       timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX category_parent_idx ON category (parent_id);
CREATE INDEX category_path_idx   ON category (path text_pattern_ops);
CREATE UNIQUE INDEX category_vwr_idx
  ON category (vwr_category_id) WHERE vwr_category_id IS NOT NULL;

-- -----------------------------------------------------------------------------
-- Médias — une image est partagée par toutes les variantes d'une famille
-- -----------------------------------------------------------------------------
CREATE TABLE media (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  storage_key  text NOT NULL UNIQUE,
  mime_type    text NOT NULL,
  byte_size    bigint,
  width        integer,
  height       integer,
  checksum     text,
  alt          text,
  created_at   timestamptz NOT NULL DEFAULT now()
);

-- -----------------------------------------------------------------------------
-- PRODUIT = famille VWR
-- -----------------------------------------------------------------------------
CREATE TABLE product (
  id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  slug              text NOT NULL UNIQUE,
  name              text NOT NULL,
  short_name        text NOT NULL,
  category_id       bigint NOT NULL REFERENCES category(id) ON DELETE RESTRICT,
  brand_id          bigint REFERENCES brand(id) ON DELETE SET NULL,
  primary_media_id  bigint REFERENCES media(id) ON DELETE SET NULL,

  description       text,
  highlights        text[] NOT NULL DEFAULT '{}',
  keywords          text[] NOT NULL DEFAULT '{}',

  -- Attributs chimiques : renseignés pour les réactifs, NULL ailleurs
  cas               text,
  formula           text,
  purity            text,
  molar_mass        text,
  cold_chain        text,

  -- Spécifications hétérogènes d'une catégorie à l'autre (gants vs colonnes
  -- HPLC vs balances) : JSONB plutôt que 200 colonnes creuses.
  -- Forme : [{"label":"Porosité","value":"0,22 µm","mono":false}, ...]
  specs             jsonb NOT NULL DEFAULT '[]'::jsonb,

  certifications_raw text,

  rating            numeric(2,1) NOT NULL DEFAULT 0 CHECK (rating BETWEEN 0 AND 5),
  review_count      integer NOT NULL DEFAULT 0 CHECK (review_count >= 0),

  is_active         boolean NOT NULL DEFAULT true,
  is_new            boolean NOT NULL DEFAULT false,
  is_promo          boolean NOT NULL DEFAULT false,

  vwr_family_id     text,
  created_at        timestamptz NOT NULL DEFAULT now(),
  updated_at        timestamptz NOT NULL DEFAULT now(),

  -- Index de recherche pondere. A = nom, B = CAS et formule,
  -- C = description et mots-cles. Maintenu par trigger et non par colonne
  -- generee : array_to_string() est STABLE, ce que PostgreSQL refuse dans
  -- une expression de generation.
  search_vector tsvector
);
CREATE INDEX product_search_idx   ON product USING gin (search_vector);

-- Alimentation de l'index de recherche.
CREATE OR REPLACE FUNCTION product_search_vector_refresh() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  NEW.search_vector :=
      setweight(to_tsvector('fr_unaccent', coalesce(NEW.name, '')), 'A')
   || setweight(to_tsvector('fr_unaccent', coalesce(NEW.short_name, '')), 'A')
   || setweight(to_tsvector('fr_unaccent', coalesce(NEW.cas, '')), 'B')
   || setweight(to_tsvector('fr_unaccent', coalesce(NEW.formula, '')), 'B')
   || setweight(to_tsvector('fr_unaccent',
        coalesce(array_to_string(NEW.keywords, ' '), '')), 'C')
   || setweight(to_tsvector('fr_unaccent', coalesce(NEW.description, '')), 'C');
  RETURN NEW;
END;
$$;

CREATE TRIGGER product_search_vector_trg
  BEFORE INSERT OR UPDATE OF name, short_name, cas, formula, keywords, description
  ON product FOR EACH ROW EXECUTE FUNCTION product_search_vector_refresh();

CREATE INDEX product_category_idx ON product (category_id) WHERE is_active;
CREATE INDEX product_brand_idx    ON product (brand_id);
CREATE INDEX product_cas_idx      ON product (cas) WHERE cas IS NOT NULL;
CREATE INDEX product_specs_idx    ON product USING gin (specs jsonb_path_ops);
CREATE UNIQUE INDEX product_vwr_idx
  ON product (vwr_family_id) WHERE vwr_family_id IS NOT NULL;

CREATE TRIGGER product_touch BEFORE UPDATE ON product
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- Galerie : vues complémentaires affichées en vignettes sur la fiche
CREATE TABLE product_media (
  product_id  bigint NOT NULL REFERENCES product(id) ON DELETE CASCADE,
  media_id    bigint NOT NULL REFERENCES media(id) ON DELETE CASCADE,
  label       text,
  position    integer NOT NULL DEFAULT 0,
  PRIMARY KEY (product_id, media_id)
);

-- -----------------------------------------------------------------------------
-- VARIANTE = article VWR. C'est l'unité vendable : elle porte la référence,
-- le conditionnement, le prix et le stock.
-- -----------------------------------------------------------------------------
CREATE TABLE variant (
  id                bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  product_id        bigint NOT NULL REFERENCES product(id) ON DELETE CASCADE,

  ref               text NOT NULL UNIQUE,
  sku               text UNIQUE,
  supplier_ref      text,
  designation       text,

  packaging         text NOT NULL,
  unit              text NOT NULL DEFAULT 'unité',

  tax_rate_id       bigint,   -- FK posée en 03
  discount_scale_id bigint,   -- FK posée en 03 ; NULL = barème par défaut

  position          integer NOT NULL DEFAULT 0,
  is_active         boolean NOT NULL DEFAULT true,
  is_discontinued   boolean NOT NULL DEFAULT false,

  source_code       text,     -- code_article VWR : clé d'upsert au ré-import
  created_at        timestamptz NOT NULL DEFAULT now(),
  updated_at        timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX variant_product_idx ON variant (product_id) WHERE is_active;
-- Recherche floue sur référence : « CHEM-ACN » doit trouver « CHEM-ACN-025 »
CREATE INDEX variant_ref_trgm_idx ON variant USING gin (ref gin_trgm_ops);
CREATE UNIQUE INDEX variant_source_idx
  ON variant (source_code) WHERE source_code IS NOT NULL;

CREATE TRIGGER variant_touch BEFORE UPDATE ON variant
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

-- -----------------------------------------------------------------------------
-- Sécurité réglementaire
-- -----------------------------------------------------------------------------
CREATE TABLE product_hazard (
  product_id  bigint NOT NULL REFERENCES product(id) ON DELETE CASCADE,
  hazard      hazard_class NOT NULL,
  PRIMARY KEY (product_id, hazard)
);

CREATE TABLE product_regulatory (
  product_id     bigint PRIMARY KEY REFERENCES product(id) ON DELETE CASCADE,
  h_statements   text[] NOT NULL DEFAULT '{}',
  p_statements   text[] NOT NULL DEFAULT '{}',
  signal_word    text,
  un_number      text,
  adr_class      text,
  packing_group  text,
  is_restricted  boolean NOT NULL DEFAULT false
);

CREATE TABLE certification (
  id     bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  code   text NOT NULL UNIQUE,
  label  text NOT NULL
);

CREATE TABLE product_certification (
  product_id       bigint NOT NULL REFERENCES product(id) ON DELETE CASCADE,
  certification_id bigint NOT NULL REFERENCES certification(id) ON DELETE CASCADE,
  PRIMARY KEY (product_id, certification_id)
);

-- -----------------------------------------------------------------------------
-- Lots analytiques — adossent le CoA téléchargeable « par lot »
-- -----------------------------------------------------------------------------
CREATE TABLE lot (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  variant_id      bigint NOT NULL REFERENCES variant(id) ON DELETE CASCADE,
  lot_number      text NOT NULL,
  manufactured_at date,
  expiry_at       date,
  analysis_at     date,
  quantity        numeric(12,3),
  created_at      timestamptz NOT NULL DEFAULT now(),
  UNIQUE (variant_id, lot_number)
);
CREATE INDEX lot_expiry_idx ON lot (expiry_at) WHERE expiry_at IS NOT NULL;

-- -----------------------------------------------------------------------------
-- Documents réglementaires : rattachés au produit (fiche technique),
-- à la variante (notice) ou au lot (CoA).
-- -----------------------------------------------------------------------------
CREATE TABLE document (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  type        document_type NOT NULL,
  label       text NOT NULL,
  media_id    bigint NOT NULL REFERENCES media(id) ON DELETE RESTRICT,
  product_id  bigint REFERENCES product(id) ON DELETE CASCADE,
  variant_id  bigint REFERENCES variant(id) ON DELETE CASCADE,
  lot_id      bigint REFERENCES lot(id) ON DELETE CASCADE,
  language    text NOT NULL DEFAULT 'fr',
  version     text,
  issued_at   date,
  is_public   boolean NOT NULL DEFAULT true,
  created_at  timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT document_one_owner CHECK (
    (product_id IS NOT NULL)::int
  + (variant_id IS NOT NULL)::int
  + (lot_id     IS NOT NULL)::int = 1
  )
);
CREATE INDEX document_product_idx ON document (product_id);
CREATE INDEX document_lot_idx     ON document (lot_id);

-- -----------------------------------------------------------------------------
-- Avis laboratoires — alimentent product.rating / review_count
-- -----------------------------------------------------------------------------
CREATE TABLE review (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  product_id      bigint NOT NULL REFERENCES product(id) ON DELETE CASCADE,
  organization_id bigint,   -- FK posée en 04
  user_id         bigint,   -- FK posée en 04
  rating          smallint NOT NULL CHECK (rating BETWEEN 1 AND 5),
  title           text,
  body            text,
  is_published    boolean NOT NULL DEFAULT false,
  created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX review_product_idx ON review (product_id) WHERE is_published;
