-- =============================================================================
-- catalog-service — copie locale des prix et du stock
--
-- Prix et stock appartiennent a pricing-service et inventory-service, dans
-- d'autres bases. Sans copie locale, le catalogue ne peut ni filtrer « en
-- stock » ni trier par prix en SQL : il faudrait filtrer apres coup, et la
-- pagination deviendrait fausse.
--
-- Alimentee par OfferSynchronizer (synchronisation periodique, voir
-- application.yml). Les cartes produit continuent d'afficher les valeurs
-- vivantes des deux services ; cette table ne sert qu'a filtrer et trier.
-- Seule la variante par defaut de chaque produit y figure : c'est elle que
-- montre la carte.
-- =============================================================================

CREATE TABLE variant_offer (
  variant_id    bigint PRIMARY KEY REFERENCES variant(id) ON DELETE CASCADE,
  price_ht      numeric(12,2),
  stock_status  text NOT NULL,
  qty_available integer NOT NULL DEFAULT 0,
  synced_at     timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX variant_offer_price_idx ON variant_offer (price_ht);
