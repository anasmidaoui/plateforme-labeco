-- =============================================================================
-- Avis des laboratoires
--
-- Déposés par un client dont une commande contenant le produit a été livrée
-- (vérifié auprès d'order-service), publiés après validation par
-- l'administration. product.rating et product.review_count sont la moyenne et
-- le nombre des avis PUBLIÉS, recalculés à chaque changement
-- (ReviewRepository.refreshRating).
-- =============================================================================

DROP INDEX IF EXISTS review_product_idx;

ALTER TABLE review
  -- Compte qui a écrit l'avis : identifiant public (UUID) d'identity-service,
  -- celui du jeton. user_id (bigint) n'a jamais été rempli.
  ADD COLUMN author_id    uuid,
  -- Affiché sous l'avis : « type de laboratoire — ville », jamais le nom du client.
  ADD COLUMN author_label text,
  ADD COLUMN status       text NOT NULL DEFAULT 'pending',
  ADD COLUMN updated_at   timestamptz NOT NULL DEFAULT now(),
  ADD COLUMN moderated_at timestamptz;

UPDATE review SET status = CASE WHEN is_published THEN 'published' ELSE 'pending' END;

ALTER TABLE review
  DROP COLUMN is_published,
  ADD CONSTRAINT review_status_check CHECK (status IN ('pending', 'published', 'rejected'));

-- Un avis par compte et par produit : le redéposer le modifie.
CREATE UNIQUE INDEX review_author_product_uq ON review (product_id, author_id);
CREATE INDEX review_published_idx ON review (product_id, updated_at DESC) WHERE status = 'published';
CREATE INDEX review_moderation_idx ON review (status, updated_at DESC);

-- Les notes affichées jusqu'ici ne reposaient sur aucun avis : on les aligne
-- sur les avis publiés, donc à zéro tant qu'il n'y en a pas.
WITH stats AS (
  SELECT product_id, round(avg(rating), 1) AS rating, count(*) AS n
  FROM review
  WHERE status = 'published'
  GROUP BY product_id
)
UPDATE product p
SET rating = COALESCE(s.rating, 0),
    review_count = COALESCE(s.n, 0)
FROM product p2
LEFT JOIN stats s ON s.product_id = p2.id
WHERE p.id = p2.id
  AND (p.rating <> COALESCE(s.rating, 0) OR p.review_count <> COALESCE(s.n, 0));
