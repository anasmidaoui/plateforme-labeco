-- =============================================================================
-- order-service — retrait des 14 commandes de demonstration
--
-- V1000 et V1001 restent en place : Flyway refuserait de demarrer si une
-- migration deja appliquee disparaissait. Celle-ci les annule : sur une base
-- existante, les commandes de demonstration disparaissent au prochain
-- demarrage ; sur une base neuve, elles sont creees puis aussitot retirees.
--
-- Seules ces references sont visees : les vraies commandes sont numerotees a
-- partir de CMD-<annee>-0500 (order_reference_seq, V2), jamais en dessous.
-- Lignes et historique de statut partent avec elles (ON DELETE CASCADE).
-- =============================================================================

DELETE FROM "order"
WHERE reference IN (
  'CMD-2026-0431', 'CMD-2026-0428', 'CMD-2026-0425', 'CMD-2026-0422', 'CMD-2026-0419',
  'CMD-2026-0415', 'CMD-2026-0411', 'CMD-2026-0408', 'CMD-2026-0404', 'CMD-2026-0399',
  'CMD-2026-0395', 'CMD-2026-0390', 'CMD-2026-0386', 'CMD-2026-0381'
);
