-- =============================================================================
-- inventory-service — réservations des commandes
--
-- Une commande passée réserve son stock (qty_reserved) ; la réservation se
-- ferme soit à l'annulation (« released » : le stock redevient disponible),
-- soit à l'expédition (« shipped » : la quantité quitte le stock physique).
-- =============================================================================

ALTER TABLE stock_reservation
  ADD COLUMN outcome text CHECK (outcome IN ('released', 'shipped')),
  -- Ouverte : ni date ni issue ; fermée : les deux.
  ADD CONSTRAINT stock_reservation_closed_chk CHECK ((released_at IS NULL) = (outcome IS NULL));

CREATE INDEX stock_reservation_order_idx ON stock_reservation (order_id);
