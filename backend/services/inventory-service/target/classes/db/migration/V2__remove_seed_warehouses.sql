-- =============================================================================
-- inventory-service — retrait des depots et du stock fictifs
--
-- V1 creait deux depots d'exemple (CASA, TNG), et l'import VWR y avait amorce
-- un stock genere (tools/import-vwr, seeded_qty) : ce n'etait pas un vrai
-- stock. Tout part ici ; les vrais depots se creent desormais dans la console
-- (page Depots), et le stock se saisit reference par reference.
--
-- Jusqu'a la premiere saisie, toutes les references s'affichent « Rupture ».
-- =============================================================================

DELETE FROM stock_reservation;
DELETE FROM stock;
DELETE FROM warehouse WHERE code IN ('CASA', 'TNG');
