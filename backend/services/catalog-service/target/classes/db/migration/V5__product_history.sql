-- =============================================================================
-- Historique des fiches produit (page Historique de la console)
--
-- Une ligne par action de l'administration : création, modification (champ
-- par champ, avant → après), archivage, restauration. Les fiches importées du
-- catalogue VWR n'ont pas d'événement « created » : la console affiche alors
-- leur date de création (product.created_at).
-- =============================================================================
CREATE TABLE product_event (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  product_id bigint NOT NULL REFERENCES product(id) ON DELETE CASCADE,
  action     text NOT NULL CHECK (action IN ('created', 'updated', 'archived', 'restored')),
  -- E-mail du compte qui a agi (jeton), null pour une action sans compte.
  actor      text,
  -- [{"field": "Désignation", "before": "…", "after": "…"}, …]
  changes    jsonb NOT NULL DEFAULT '[]'::jsonb,
  at         timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX product_event_product_idx ON product_event (product_id, at DESC);
