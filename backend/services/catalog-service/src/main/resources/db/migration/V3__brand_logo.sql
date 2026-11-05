-- Logo d'une marque, depose depuis la console. Quelques dizaines de Ko :
-- garde en base, il suit les sauvegardes sans volume de fichiers a part.
-- Table separee pour que la liste des marques ne charge pas les images.
CREATE TABLE brand_logo (
  brand_id   bigint PRIMARY KEY REFERENCES brand(id) ON DELETE CASCADE,
  content    bytea NOT NULL,
  mime_type  text NOT NULL CHECK (mime_type IN ('image/png', 'image/jpeg', 'image/webp')),
  updated_at timestamptz NOT NULL DEFAULT now()
);
