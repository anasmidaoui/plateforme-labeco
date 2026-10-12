-- =============================================================================
-- LabEco Maroc — 01. Extensions, configuration de recherche et types métier
-- PostgreSQL 16+
-- =============================================================================

CREATE EXTENSION IF NOT EXISTS unaccent;   -- recherche insensible aux accents
CREATE EXTENSION IF NOT EXISTS pg_trgm;    -- recherche floue sur références / CAS
CREATE EXTENSION IF NOT EXISTS citext;     -- e-mails insensibles à la casse
CREATE EXTENSION IF NOT EXISTS btree_gin;  -- index composites GIN

-- -----------------------------------------------------------------------------
-- Configuration de recherche plein texte française SANS accents.
-- Indispensable : le front cherche déjà « acetonitrile » et doit trouver
-- « acétonitrile ». Déclarée comme configuration nommée, elle reste IMMUTABLE
-- et donc utilisable dans une colonne générée et dans un index.
-- -----------------------------------------------------------------------------
CREATE TEXT SEARCH CONFIGURATION fr_unaccent (COPY = french);
ALTER TEXT SEARCH CONFIGURATION fr_unaccent
  ALTER MAPPING FOR hword, hword_part, word
  WITH unaccent, french_stem;

-- -----------------------------------------------------------------------------
-- Types énumérés — les libellés correspondent EXACTEMENT aux unions
-- TypeScript de src/app/core/models/. Aucune table de correspondance n'est
-- nécessaire entre l'API et le front.
-- -----------------------------------------------------------------------------

-- catalog.ts : StockStatus
CREATE TYPE stock_status AS ENUM ('in-stock', 'low-stock', 'out-of-stock', 'on-order');

-- catalog.ts : HazardClass (pictogrammes SGH/CLP)
CREATE TYPE hazard_class AS ENUM (
  'inflammable', 'toxique', 'corrosif', 'irritant', 'comburant', 'environnement'
);

-- catalog.ts : ProductDocument.type
CREATE TYPE document_type AS ENUM (
  'FDS', 'CoA', 'Fiche technique', 'Certificat', 'Notice'
);

-- commerce.ts : OrderStatus
CREATE TYPE order_status AS ENUM (
  'en-attente', 'validee', 'en-preparation', 'expediee', 'livree', 'annulee'
);

-- commerce.ts : QuoteStatus
CREATE TYPE quote_status AS ENUM (
  'brouillon', 'envoyee', 'en-negociation', 'acceptee', 'expiree'
);

-- commerce.ts : PaymentMethod
CREATE TYPE payment_method AS ENUM (
  'virement', 'bon-de-commande', 'carte', 'compte-30j'
);

-- user.ts : UserRole — rôle plateforme
CREATE TYPE user_role AS ENUM ('client', 'admin');

-- Rôle DANS l'organisation B2B (distinct du rôle plateforme) : l'espace client
-- parle d'équipe et de droits d'achat.
CREATE TYPE org_role AS ENUM ('proprietaire', 'acheteur', 'approbateur', 'lecteur');

CREATE TYPE organization_status AS ENUM ('en-validation', 'active', 'suspendue', 'fermee');

CREATE TYPE invoice_status AS ENUM ('emise', 'payee', 'en-retard', 'annulee');

-- -----------------------------------------------------------------------------
-- Déclencheur générique de mise à jour d'horodatage
-- -----------------------------------------------------------------------------
CREATE OR REPLACE FUNCTION set_updated_at() RETURNS trigger
LANGUAGE plpgsql AS $$
BEGIN
  NEW.updated_at := now();
  RETURN NEW;
END;
$$;
