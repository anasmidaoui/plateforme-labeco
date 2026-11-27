-- Schéma minimal pour DemoDataFlywayConfigTest (H2), à l'image de db/migration d'identity-service.
CREATE TABLE app_user (
  id        INT PRIMARY KEY,
  email     VARCHAR(160) NOT NULL UNIQUE,
  role      VARCHAR(20)  NOT NULL,
  is_active BOOLEAN      NOT NULL DEFAULT TRUE
);

-- Un compte réel, présent quel que soit l'environnement.
INSERT INTO app_user (id, email, role) VALUES (10, 'responsable@laboratoire.example', 'client');
