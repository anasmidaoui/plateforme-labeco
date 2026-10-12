-- =============================================================================
-- LabEco Maroc — 05. Panier, devis, commandes, factures
--
-- Règle non négociable : une ligne de devis ou de commande FIGE le prix, le
-- libellé et le taux de TVA au moment de sa création. On ne rejoint jamais la
-- table price pour réafficher une commande passée, sinon une hausse tarifaire
-- réécrit rétroactivement l'historique et les factures ne tombent plus juste.
-- =============================================================================

-- -----------------------------------------------------------------------------
-- Panier. Vivant : les prix y sont recalculés à chaque lecture, jamais figés.
-- Un panier anonyme (avant connexion) est identifié par un jeton, puis
-- rattaché au compte à la connexion.
-- -----------------------------------------------------------------------------
CREATE TABLE cart (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  public_id       uuid NOT NULL UNIQUE DEFAULT gen_random_uuid(),
  organization_id bigint REFERENCES organization(id) ON DELETE CASCADE,
  user_id         bigint REFERENCES app_user(id) ON DELETE SET NULL,
  anonymous_token text UNIQUE,
  currency        char(3) NOT NULL DEFAULT 'MAD',
  created_at      timestamptz NOT NULL DEFAULT now(),
  updated_at      timestamptz NOT NULL DEFAULT now(),
  expires_at      timestamptz NOT NULL DEFAULT now() + interval '30 days',
  CONSTRAINT cart_owner CHECK (user_id IS NOT NULL OR anonymous_token IS NOT NULL)
);
CREATE INDEX cart_user_idx ON cart (user_id);
CREATE INDEX cart_expiry_idx ON cart (expires_at);

CREATE TRIGGER cart_touch BEFORE UPDATE ON cart
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE cart_line (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  cart_id    bigint NOT NULL REFERENCES cart(id) ON DELETE CASCADE,
  variant_id bigint NOT NULL REFERENCES variant(id) ON DELETE CASCADE,
  quantity   integer NOT NULL CHECK (quantity > 0),
  added_at   timestamptz NOT NULL DEFAULT now(),
  UNIQUE (cart_id, variant_id)
);

-- -----------------------------------------------------------------------------
-- Devis proforma. quote_line.variant_id est NULLABLE : le formulaire de
-- cotation accepte des références libres saisies par le client, qui ne
-- correspondent pas encore à une variante du catalogue.
-- -----------------------------------------------------------------------------
CREATE TABLE quote (
  id                   bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  reference            text NOT NULL UNIQUE,      -- « DEV-2026-0188 »
  organization_id      bigint REFERENCES organization(id) ON DELETE SET NULL,
  requested_by_user_id bigint REFERENCES app_user(id) ON DELETE SET NULL,
  assigned_to_user_id  bigint REFERENCES app_user(id) ON DELETE SET NULL,

  status               quote_status NOT NULL DEFAULT 'brouillon',
  currency             char(3) NOT NULL DEFAULT 'MAD',

  -- Instantané du demandeur : un prospect sans compte peut demander un devis
  contact_company      text NOT NULL,
  contact_ice          text,
  contact_name         text NOT NULL,
  contact_email        citext NOT NULL,
  contact_phone        text,
  laboratory_type      text,
  delivery_city        text,
  deadline             date,
  budget_band          text,
  needs_technical_visit boolean NOT NULL DEFAULT false,
  comment              text,

  negotiated_discount_pct numeric(5,2) NOT NULL DEFAULT 0
    CHECK (negotiated_discount_pct >= 0 AND negotiated_discount_pct < 100),
  subtotal_ht          numeric(12,2) NOT NULL DEFAULT 0,
  discount_amount_ht   numeric(12,2) NOT NULL DEFAULT 0,
  total_ht             numeric(12,2) NOT NULL DEFAULT 0,
  vat_amount           numeric(12,2) NOT NULL DEFAULT 0,
  total_ttc            numeric(12,2) NOT NULL DEFAULT 0,

  issued_at            timestamptz,
  valid_until          date,
  created_at           timestamptz NOT NULL DEFAULT now(),
  updated_at           timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX quote_org_idx    ON quote (organization_id, created_at DESC);
CREATE INDEX quote_status_idx ON quote (status) WHERE status <> 'expiree';

CREATE TRIGGER quote_touch BEFORE UPDATE ON quote
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE quote_line (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  quote_id      bigint NOT NULL REFERENCES quote(id) ON DELETE CASCADE,
  variant_id    bigint REFERENCES variant(id) ON DELETE SET NULL,
  ref_snapshot  text NOT NULL,
  name_snapshot text NOT NULL,
  quantity      integer NOT NULL CHECK (quantity > 0),
  unit_price_ht numeric(12,2) NOT NULL DEFAULT 0 CHECK (unit_price_ht >= 0),
  discount_pct  numeric(5,2) NOT NULL DEFAULT 0,
  tax_rate      numeric(5,4) NOT NULL DEFAULT 0.2000,
  line_total_ht numeric(12,2) NOT NULL DEFAULT 0,
  position      integer NOT NULL DEFAULT 0
);
CREATE INDEX quote_line_quote_idx ON quote_line (quote_id);

-- -----------------------------------------------------------------------------
-- Commandes. Les adresses sont RECOPIÉES, pas référencées : si le client
-- renomme ou supprime un site six mois plus tard, la commande doit continuer
-- à montrer où elle a réellement été livrée.
-- -----------------------------------------------------------------------------
CREATE TABLE "order" (
  id                  bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  reference           text NOT NULL UNIQUE,      -- « CMD-2026-0431 »
  organization_id     bigint NOT NULL REFERENCES organization(id) ON DELETE RESTRICT,
  placed_by_user_id   bigint REFERENCES app_user(id) ON DELETE SET NULL,
  quote_id            bigint REFERENCES quote(id) ON DELETE SET NULL,

  status              order_status NOT NULL DEFAULT 'en-attente',
  payment_method      payment_method NOT NULL,
  purchase_order_number text,                    -- bon de commande administratif
  currency            char(3) NOT NULL DEFAULT 'MAD',

  -- Instantané de livraison
  delivery_contact    text NOT NULL,
  delivery_phone      text,
  delivery_address    text NOT NULL,
  delivery_city       text NOT NULL,
  delivery_postal_code text,
  delivery_notes      text,
  -- Instantané de facturation
  billing_company     text NOT NULL,
  billing_ice         text,
  billing_address     text NOT NULL,
  billing_city        text NOT NULL,

  subtotal_ht         numeric(12,2) NOT NULL DEFAULT 0,
  volume_discount_ht  numeric(12,2) NOT NULL DEFAULT 0,
  shipping_ht         numeric(12,2) NOT NULL DEFAULT 0,
  total_ht            numeric(12,2) NOT NULL DEFAULT 0,
  vat_amount          numeric(12,2) NOT NULL DEFAULT 0,
  total_ttc           numeric(12,2) NOT NULL DEFAULT 0,

  carrier             text,
  tracking_number     text,
  expected_delivery_at date,
  shipped_at          timestamptz,
  delivered_at        timestamptz,

  placed_at           timestamptz NOT NULL DEFAULT now(),
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX order_org_idx    ON "order" (organization_id, placed_at DESC);
CREATE INDEX order_status_idx ON "order" (status);
CREATE INDEX order_placed_idx ON "order" (placed_at DESC);

CREATE TRIGGER order_touch BEFORE UPDATE ON "order"
  FOR EACH ROW EXECUTE FUNCTION set_updated_at();

CREATE TABLE order_line (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id      bigint NOT NULL REFERENCES "order"(id) ON DELETE CASCADE,
  variant_id    bigint REFERENCES variant(id) ON DELETE SET NULL,
  lot_id        bigint REFERENCES lot(id) ON DELETE SET NULL,

  -- Instantanés : la ligne reste lisible même si le produit est retiré
  ref_snapshot      text NOT NULL,
  name_snapshot     text NOT NULL,
  packaging_snapshot text,

  quantity      integer NOT NULL CHECK (quantity > 0),
  unit_price_ht numeric(12,2) NOT NULL CHECK (unit_price_ht >= 0),
  discount_pct  numeric(5,2) NOT NULL DEFAULT 0,
  tax_rate      numeric(5,4) NOT NULL,
  line_total_ht numeric(12,2) NOT NULL,
  position      integer NOT NULL DEFAULT 0
);
CREATE INDEX order_line_order_idx   ON order_line (order_id);
CREATE INDEX order_line_variant_idx ON order_line (variant_id);

-- Journal des changements d'état : qui a validé, quand, pourquoi.
CREATE TABLE order_status_history (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id    bigint NOT NULL REFERENCES "order"(id) ON DELETE CASCADE,
  from_status order_status,
  to_status   order_status NOT NULL,
  changed_by  bigint REFERENCES app_user(id) ON DELETE SET NULL,
  note        text,
  changed_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX order_status_history_order_idx
  ON order_status_history (order_id, changed_at DESC);

-- Réservation de stock : trace qui immobilise quoi, pour pouvoir relâcher
-- proprement à l'annulation ou à l'expiration.
CREATE TABLE stock_reservation (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id     bigint REFERENCES "order"(id) ON DELETE CASCADE,
  variant_id   bigint NOT NULL REFERENCES variant(id) ON DELETE CASCADE,
  warehouse_id bigint NOT NULL REFERENCES warehouse(id) ON DELETE RESTRICT,
  quantity     integer NOT NULL CHECK (quantity > 0),
  released_at  timestamptz,
  created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX stock_reservation_open_idx
  ON stock_reservation (variant_id) WHERE released_at IS NULL;

-- -----------------------------------------------------------------------------
-- Factures
-- -----------------------------------------------------------------------------
CREATE TABLE invoice (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id    bigint NOT NULL REFERENCES "order"(id) ON DELETE RESTRICT,
  number      text NOT NULL UNIQUE,
  status      invoice_status NOT NULL DEFAULT 'emise',
  issued_at   date NOT NULL DEFAULT CURRENT_DATE,
  due_at      date,
  total_ht    numeric(12,2) NOT NULL,
  vat_amount  numeric(12,2) NOT NULL,
  total_ttc   numeric(12,2) NOT NULL,
  paid_at     timestamptz,
  media_id    bigint REFERENCES media(id) ON DELETE SET NULL,  -- PDF
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX invoice_order_idx ON invoice (order_id);
CREATE INDEX invoice_unpaid_idx ON invoice (due_at) WHERE status <> 'payee';

-- -----------------------------------------------------------------------------
-- Traçabilité des imports VWR : 31 031 lignes ne passent jamais du premier
-- coup, il faut savoir ce qui a échoué et pourquoi.
-- -----------------------------------------------------------------------------
CREATE TABLE import_batch (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  source       text NOT NULL,
  file_name    text NOT NULL,
  started_at   timestamptz NOT NULL DEFAULT now(),
  finished_at  timestamptz,
  rows_total   integer NOT NULL DEFAULT 0,
  rows_created integer NOT NULL DEFAULT 0,
  rows_updated integer NOT NULL DEFAULT 0,
  rows_failed  integer NOT NULL DEFAULT 0,
  fx_rate_id   bigint REFERENCES fx_rate(id) ON DELETE SET NULL
);

CREATE TABLE import_error (
  id           bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  batch_id     bigint NOT NULL REFERENCES import_batch(id) ON DELETE CASCADE,
  line_number  integer,
  source_code  text,
  column_name  text,
  message      text NOT NULL,
  raw_row      jsonb
);
CREATE INDEX import_error_batch_idx ON import_error (batch_id);

-- -----------------------------------------------------------------------------
-- Journal d'audit des actions sensibles de la console d'administration
-- -----------------------------------------------------------------------------
CREATE TABLE audit_log (
  id          bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  actor_id    bigint REFERENCES app_user(id) ON DELETE SET NULL,
  action      text NOT NULL,             -- 'order.status_changed', 'price.updated'
  entity_type text NOT NULL,
  entity_id   bigint,
  before      jsonb,
  after       jsonb,
  ip_address  inet,
  created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX audit_log_entity_idx ON audit_log (entity_type, entity_id, created_at DESC);
CREATE INDEX audit_log_actor_idx  ON audit_log (actor_id, created_at DESC);
