-- Migration livrée APRÈS que la base a reçu la démonstration (V1000) : elle doit
-- encore s'appliquer en production (out-of-order), comme V2 d'identity-service.
CREATE TABLE contact_message (
  id   INT PRIMARY KEY,
  body VARCHAR(500) NOT NULL
);
