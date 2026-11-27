-- Migration future numérotée AU-DESSUS de la démonstration (V1000) : Flyway
-- range alors V1000, appliquée mais absente sans db/demo, parmi les migrations
-- « manquantes » au lieu des « futures ». Cas que DemoDataFlywayConfig tolère.
CREATE TABLE order_audit (
  id    INT PRIMARY KEY,
  label VARCHAR(200) NOT NULL
);
