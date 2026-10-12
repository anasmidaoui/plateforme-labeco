-- =============================================================================
-- order-service — rattachement des commandes de demonstration
--
-- client@labeco.ma appartient au « Laboratoire Al Madina Analyses », la
-- premiere organisation creee par identity-service (son db/demo V1000) : id 1.
-- Ses trois commandes lui reviennent.
--
-- Les autres laboratoires de la demonstration n'ont pas de compte : leurs
-- commandes gardent organization_id NULL et ne sont visibles que de
-- l'administration.
-- =============================================================================

UPDATE "order"
SET organization_id = 1
WHERE billing_company = 'Laboratoire Al Madina Analyses'
  AND organization_id IS NULL;
