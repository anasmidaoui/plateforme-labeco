-- =============================================================================
-- quote-service — API des devis
--
-- Numerotation : DEV-<annee>-<sequence sur 4 chiffres>. Une demande recue
-- depuis la boutique est au statut « brouillon » (a chiffrer) ; issued_at est
-- pose quand LabEco envoie le devis, ce qui donne le delai d'emission reel.
-- =============================================================================

CREATE SEQUENCE quote_reference_seq START WITH 1;
