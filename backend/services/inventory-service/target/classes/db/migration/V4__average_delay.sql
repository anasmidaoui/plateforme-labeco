-- =============================================================================
-- Délai moyen d'approvisionnement
--
-- Réglé par produit dans la console (appliqué à chacun de ses conditionnements).
-- Quand le stock est épuisé, la référence s'affiche « Délai moyen : N j » au
-- lieu de « Rupture » : elle se commande, LabEco l'approvisionne auprès du
-- fournisseur. Pas de ligne = pas de délai moyen.
-- =============================================================================
CREATE TABLE variant_supply (
  variant_id         bigint PRIMARY KEY,   -- catalog-service, sans FK
  average_delay_days smallint NOT NULL CHECK (average_delay_days BETWEEN 1 AND 365),
  updated_at         timestamptz NOT NULL DEFAULT now()
);
