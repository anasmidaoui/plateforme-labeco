-- =============================================================================
-- Qui a fait avancer la commande (page Historique de la console)
--
-- E-mail du compte : le client qui l'a passée, puis l'administrateur qui l'a
-- validée, préparée, expédiée, livrée ou annulée. Vide pour les étapes
-- enregistrées avant cette migration. changed_by (bigint) n'a jamais été
-- rempli : les comptes sont identifiés par un UUID.
-- =============================================================================
ALTER TABLE order_status_history ADD COLUMN actor text;
