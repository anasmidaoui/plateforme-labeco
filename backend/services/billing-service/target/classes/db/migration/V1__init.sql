-- =============================================================================
-- billing-service — schema initial
--
-- Decoupe du schema consolide (db/reference). Les colonnes suffixees _id qui
-- pointent vers un AUTRE service sont de simples bigint, sans contrainte de
-- cle etrangere : les bases sont separees.
-- =============================================================================

CREATE TYPE invoice_status AS ENUM ('emise', 'payee', 'en-retard', 'annulee');

CREATE TABLE invoice (
  id              bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  order_id        bigint NOT NULL,   -- order-service, sans FK
  organization_id bigint NOT NULL,   -- identity-service, sans FK
  number          text NOT NULL UNIQUE,
  status          invoice_status NOT NULL DEFAULT 'emise',
  issued_at       date NOT NULL DEFAULT CURRENT_DATE,
  due_at          date,
  currency        char(3) NOT NULL DEFAULT 'MAD',
  total_ht        numeric(12,2) NOT NULL,
  vat_amount      numeric(12,2) NOT NULL,
  total_ttc       numeric(12,2) NOT NULL,
  paid_at         timestamptz,
  media_id        bigint,   -- media-service, sans FK
  created_at      timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX invoice_order_idx  ON invoice (order_id);
CREATE INDEX invoice_org_idx    ON invoice (organization_id, issued_at DESC);
CREATE INDEX invoice_unpaid_idx ON invoice (due_at) WHERE status <> 'payee';

-- Encours consomme par compte : calcule, jamais stocke.
CREATE VIEW v_organization_credit AS
SELECT organization_id,
       COALESCE(SUM(total_ttc) FILTER (WHERE status IN ('emise', 'en-retard')), 0) AS credit_used
FROM invoice
GROUP BY organization_id;
