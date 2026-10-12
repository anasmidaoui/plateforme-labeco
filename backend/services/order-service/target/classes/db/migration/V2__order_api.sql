-- =============================================================================
-- order-service — ouverture de l'API commandes
-- =============================================================================

-- identity-service n'expose pas encore d'API : le front ne connait pas
-- l'identifiant d'organisation. La societe facturee (billing_company) tient
-- lieu de client en attendant.
ALTER TABLE "order" ALTER COLUMN organization_id DROP NOT NULL;

-- Numero de lot tel qu'imprime sur le bon de livraison (ex. « L26-0891 »).
-- lot_id pointe vers catalog-service, qui ne gere pas encore les lots.
ALTER TABLE order_line ADD COLUMN lot_number text;

-- Numerotation des commandes : CMD-<annee>-<sequence sur 4 chiffres>.
-- Demarre au-dessus des references deja emises par la demonstration.
CREATE SEQUENCE order_reference_seq START WITH 500;
