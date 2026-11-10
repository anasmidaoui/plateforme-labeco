-- =============================================================================
-- Historique du stock (page Historique de la console)
--
-- Les saisies de l'administration : stock, seuil, délai, réapprovisionnement
-- d'un dépôt (avant → après), et le délai moyen d'un produit. Les mouvements
-- dus aux commandes (réservé, expédié, rendu) ne sont pas recopiés ici : ils
-- se lisent dans stock_reservation, qui les date déjà.
-- =============================================================================
CREATE TABLE stock_event (
  id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  variant_id     bigint NOT NULL,   -- catalog-service, sans FK
  -- Code du dépôt saisi ; null pour un réglage du produit (délai moyen).
  warehouse_code text,
  kind           text NOT NULL CHECK (kind IN ('adjustment', 'average_delay')),
  actor          text,
  -- [{"field": "En stock", "before": "40", "after": "35"}, …]
  changes        jsonb NOT NULL DEFAULT '[]'::jsonb,
  at             timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX stock_event_variant_idx ON stock_event (variant_id, at DESC);
