-- =============================================================================
-- billing-service — ouverture de l'API factures
--
-- Une facture est une piece comptable : une fois emise, elle ne change plus.
-- Tout ce qu'elle affiche est donc RECOPIE de la commande au moment de
-- l'emission (societe, adresse, lignes, totaux) au lieu d'etre relu dans
-- order-service, ou la commande peut encore evoluer.
--
-- La table invoice n'a jamais ete alimentee (le service n'exposait rien) : les
-- colonnes obligatoires s'ajoutent sans valeur par defaut.
-- =============================================================================

-- Les commandes de demonstration sans compte (organization_id NULL dans
-- order-service) restent facturables ; seule l'administration les voit.
ALTER TABLE invoice ALTER COLUMN organization_id DROP NOT NULL;

ALTER TABLE invoice
  ADD COLUMN order_reference       text NOT NULL,
  ADD COLUMN payment_method        text NOT NULL,
  ADD COLUMN purchase_order_number text,
  ADD COLUMN billing_company       text NOT NULL,
  ADD COLUMN billing_ice           text,
  ADD COLUMN billing_address       text NOT NULL,
  ADD COLUMN billing_city          text NOT NULL,
  ADD COLUMN subtotal_ht           numeric(12,2) NOT NULL,
  ADD COLUMN volume_discount_ht    numeric(12,2) NOT NULL,
  ADD COLUMN shipping_ht           numeric(12,2) NOT NULL,
  ADD COLUMN payment_reference     text,
  ADD COLUMN cancelled_at          timestamptz,
  ADD COLUMN cancel_reason         text;

-- Une seule facture en vigueur par commande. Une facture annulee libere la
-- commande, qui peut alors etre refacturee.
CREATE UNIQUE INDEX invoice_order_active_idx ON invoice (order_id) WHERE status <> 'annulee';

CREATE TABLE invoice_line (
  id             bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  invoice_id     bigint NOT NULL REFERENCES invoice(id) ON DELETE CASCADE,
  position       integer NOT NULL,
  ref            text NOT NULL,
  name           text NOT NULL,
  quantity       integer NOT NULL CHECK (quantity > 0),
  unit_price_ht  numeric(12,2) NOT NULL CHECK (unit_price_ht >= 0),
  tax_rate       numeric(5,4) NOT NULL,
  line_total_ht  numeric(12,2) NOT NULL
);
CREATE INDEX invoice_line_invoice_idx ON invoice_line (invoice_id, position);

-- Numerotation continue et sans trou, exigee pour les factures : une
-- SEQUENCE PostgreSQL saute des numeros quand une transaction echoue. Le
-- compteur est incremente dans la transaction qui cree la facture : si elle
-- echoue, le numero n'est pas consomme.
CREATE TABLE invoice_counter (
  year        integer PRIMARY KEY,
  last_number integer NOT NULL CHECK (last_number > 0)
);
