-- =============================================================================
-- Donnees de demonstration : les 14 commandes affichees jusqu'ici par le mock
-- du front (frontend/src/app/core/data/operations.ts), pour que la console
-- d'administration ne demarre pas vide.
--
-- Emplacement separe (db/demo) : a retirer de spring.flyway.locations pour une
-- base de production.
-- =============================================================================

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0431', 'expediee', 'compte-30j', 'Salma El Amrani', '12, rue Ibn Battouta, Maârif',
  'Casablanca', 'Laboratoire Al Madina Analyses', '12, rue Ibn Battouta, Maârif', 'Casablanca', 'NVL-EXP-884210',
  '2026-09-22', '2026-09-18 10:00+01', '2026-09-18 16:00+01', NULL);
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('CHEM-ACN-025', 'Acétonitrile gradient HPLC 2,5 L', 6, 403.2, 0, 'L26-0891'),
  ('TIP-FLT-1000-S', 'Pointes à filtre 1000 µL (960)', 4, 854.4, 1, 'L26-0452')
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0431';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0428', 'en-preparation', 'bon-de-commande', 'Rachid Toufiq', '1, quartier des Hôpitaux',
  'Casablanca', 'CHU Ibn Rochd — Pôle Biochimie', '1, quartier des Hôpitaux', 'Casablanca', NULL,
  '2026-09-25', '2026-09-16 10:00+01', NULL, NULL);
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('NL-CENT-4R-2025', 'Centrifugeuse NovaSpin Pro 4R', 1, 18900, 0, NULL),
  ('ROT-SW4-250', 'Rotor oscillant 4 × 250 mL', 1, 6800, 1, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0428';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0425', 'livree', 'virement', 'Nadia Chraibi', '1, place Louis Pasteur',
  'Casablanca', 'Institut Pasteur Maroc', '1, place Louis Pasteur', 'Casablanca', 'NVL-FRD-771093',
  '2026-09-17', '2026-09-15 10:00+01', '2026-09-15 16:00+01', '2026-09-17 11:00+01');
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('LS-MMX-PCR', 'Master Mix qPCR 2× (200 rxn)', 3, 3120, 0, 'BIO-26-114'),
  ('LS-KIT-DNA', 'Kit extraction ADN (50 prép.)', 2, 2688, 1, 'BIO-26-088')
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0425';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0422', 'livree', 'compte-30j', 'Salma El Amrani', '12, rue Ibn Battouta, Maârif',
  'Casablanca', 'Laboratoire Al Madina Analyses', '12, rue Ibn Battouta, Maârif', 'Casablanca', 'NVL-EXP-880021',
  '2026-09-14', '2026-09-12 10:00+01', '2026-09-12 16:00+01', '2026-09-14 11:00+01');
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('EPI-GLV-100B', 'Gants nitrile bleu (100)', 40, 73.1, 0, NULL),
  ('TIP-STD-0200-B', 'Pointes standard 200 µL (1000)', 12, 168.35, 1, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0422';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0419', 'en-attente', 'bon-de-commande', 'Omar Belkadi', 'Avenue Ibn Battouta, BP 1014',
  'Rabat', 'Faculté des Sciences — Université Mohammed V', 'Avenue Ibn Battouta, BP 1014', 'Rabat', NULL,
  NULL, '2026-09-10 10:00+01', NULL, NULL);
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('VER-FIOLE-100', 'Fiole jaugée classe A 100 mL', 25, 206.4, 0, NULL),
  ('VER-BECH-250', 'Béchers 250 mL (lot de 10)', 8, 391.3, 1, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0419';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0415', 'expediee', 'virement', 'Hind Ouazzani', 'Zone industrielle Sidi Ghanem',
  'Marrakech', 'Laboratoire Régional d’Analyses Agroalimentaires', 'Zone industrielle Sidi Ghanem', 'Marrakech', 'NVL-ADR-556712',
  '2026-09-23', '2026-09-08 10:00+01', '2026-09-08 16:00+01', NULL);
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('CHEM-H2SO4-1L', 'Acide sulfurique 95-97% 1 L', 10, 241.15, 0, 'CHM-26-3312'),
  ('EPI-GLV-CHEM', 'Gants nitrile EN 374 (50)', 15, 131.95, 1, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0415';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0411', 'validee', 'compte-30j', 'Karim Ziani', 'Zone franche Tanger Automotive City',
  'Tanger', 'BioPharma Industries Tanger', 'Zone franche Tanger Automotive City', 'Tanger', NULL,
  '2026-09-24', '2026-09-05 10:00+01', NULL, NULL);
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('CHR-C18-250', 'Colonne C18 250 × 4,6 mm', 2, 4656, 0, NULL),
  ('CHR-VIAL-2ML', 'Vials 2 mL septa PTFE (100)', 10, 582.4, 1, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0411';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0408', 'annulee', 'carte', 'Fatima Zahra Berrada', 'Boulevard Zerktouni',
  'Casablanca', 'Clinique Atlas — Laboratoire intégré', 'Boulevard Zerktouni', 'Casablanca', NULL,
  NULL, '2026-09-03 10:00+01', NULL, NULL);
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('EQ-CENT-15K', 'Centrifugeuse ventilée 15 000 rpm', 1, 18900, 0, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0408';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0404', 'livree', 'bon-de-commande', 'Mehdi Alaoui', 'Avenue Hassan II',
  'Rabat', 'ONSSA — Laboratoire Officiel', 'Avenue Hassan II', 'Rabat', 'NVL-EXP-873344',
  '2026-09-01', '2026-08-29 10:00+01', '2026-08-29 16:00+01', '2026-09-01 11:00+01');
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('CS-PETRI-90', 'Boîtes de Pétri 90 mm (500)', 6, 655.2, 0, 'PLA-26-201'),
  ('CS-TB-50ML-ST', 'Tubes coniques 50 mL (500)', 4, 1046.5, 1, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0404';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0399', 'livree', 'compte-30j', 'Salma El Amrani', '12, rue Ibn Battouta, Maârif',
  'Casablanca', 'Laboratoire Al Madina Analyses', '12, rue Ibn Battouta, Maârif', 'Casablanca', 'NVL-EXP-866540',
  '2026-08-28', '2026-08-26 10:00+01', '2026-08-26 16:00+01', '2026-08-28 11:00+01');
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('MP-1000-PRO', 'Micropipette 100–1000 µL', 3, 1319.5, 0, NULL),
  ('ACC-STAND-CAROU', 'Support carrousel 6 pipettes', 1, 890, 1, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0399';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0395', 'livree', 'virement', 'Youssef Naciri', 'Route de Meknès',
  'Fès', 'Laboratoire Vétérinaire Régional', 'Route de Meknès', 'Fès', 'NVL-EXP-861277',
  '2026-08-25', '2026-08-22 10:00+01', '2026-08-22 16:00+01', '2026-08-25 11:00+01');
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('SER-PIP-10ML', 'Pipettes sérologiques 10 mL (200)', 8, 559.65, 0, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0395';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0390', 'livree', 'bon-de-commande', 'Imane Sefrioui', 'Avenue de la Victoire',
  'Settat', 'Centre de Recherche Agronomique', 'Avenue de la Victoire', 'Settat', NULL,
  '2026-09-30', '2026-08-19 10:00+01', '2026-08-19 16:00+01', '2026-09-30 11:00+01');
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('MOB-PAIL-180', 'Paillasse Trespa 1 800 mm', 3, 12212, 0, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0390';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0386', 'livree', 'compte-30j', 'Khalid Moutawakil', 'Zone industrielle',
  'Casablanca', 'Laboratoire Qualité — Cosumar', 'Zone industrielle', 'Casablanca', 'NVL-EXP-854109',
  '2026-08-17', '2026-08-14 10:00+01', '2026-08-14 16:00+01', '2026-08-17 11:00+01');
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('CHEM-MEOH-025', 'Méthanol gradient HPLC 2,5 L', 12, 282.1, 0, 'CHM-26-2980')
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0386';

INSERT INTO "order" (reference, status, payment_method, delivery_contact, delivery_address,
  delivery_city, billing_company, billing_address, billing_city, tracking_number,
  expected_delivery_at, placed_at, shipped_at, delivered_at)
VALUES ('CMD-2026-0381', 'livree', 'virement', 'Sanaa Bennis', 'Avenue Hassan II',
  'Agadir', 'Laboratoire Biolab Agadir', 'Avenue Hassan II', 'Agadir', 'NVL-EXP-847882',
  '2026-08-14', '2026-08-11 10:00+01', '2026-08-11 16:00+01', '2026-08-14 11:00+01');
INSERT INTO order_line (order_id, ref_snapshot, name_snapshot, quantity, unit_price_ht, tax_rate, line_total_ht, position, lot_number)
SELECT id, l.ref, l.name, l.qty, l.price, 0.20, round(l.qty * l.price, 2), l.pos, l.lot
FROM "order", (VALUES
  ('EPI-GLV-100B', 'Gants nitrile bleu (100)', 60, 73.1, 0, NULL),
  ('CLN-DECON-5L', 'Détergent décontamination 5 L', 5, 364.8, 1, NULL)
) AS l(ref, name, qty, price, pos, lot)
WHERE reference = 'CMD-2026-0381';

-- Totaux recalcules depuis les lignes, TVA 20 %.
UPDATE "order" o SET
  subtotal_ht = t.ht, total_ht = t.ht,
  vat_amount  = round(t.ht * 0.20, 2),
  total_ttc   = t.ht + round(t.ht * 0.20, 2)
FROM (SELECT order_id, sum(line_total_ht) AS ht FROM order_line GROUP BY order_id) t
WHERE t.order_id = o.id;

INSERT INTO order_status_history (order_id, from_status, to_status, note, changed_at)
SELECT id, NULL, status, 'Import des donnees de demonstration', placed_at FROM "order";
