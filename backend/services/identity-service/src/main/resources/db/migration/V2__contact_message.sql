-- =============================================================================
-- identity-service — messages de la page « Assistance & Contact »
--
-- Le message est enregistre AVANT l'envoi de l'e-mail au service client : un
-- serveur SMTP en panne ne perd rien, la console d'administration liste les
-- messages recus et ceux deja traites.
-- =============================================================================

CREATE TABLE contact_message (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  subject         text NOT NULL CHECK (subject IN
                    ('commercial', 'commande', 'sav', 'catalogue', 'compte', 'autre')),
  name            text NOT NULL,
  email           text NOT NULL,
  phone           text,
  company         text,
  order_reference text,
  message         text NOT NULL,
  created_at      timestamptz NOT NULL DEFAULT now(),
  handled_at      timestamptz,
  handled_note    text
);
-- Limite d'envoi par adresse : les messages recents d'un expediteur.
CREATE INDEX contact_message_email_idx ON contact_message (lower(email), created_at DESC);
CREATE INDEX contact_message_open_idx  ON contact_message (created_at DESC) WHERE handled_at IS NULL;
