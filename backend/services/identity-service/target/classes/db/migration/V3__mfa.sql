-- =============================================================================
-- identity-service — authentification multifacteur (TOTP, RFC 6238) des
-- administrateurs
--
-- Migration ADDITIVE : quatre tables neuves, aucune table ni ligne existante
-- modifiée. Transition : un administrateur existant n'a pas de ligne user_mfa ;
-- à sa prochaine connexion, il doit configurer le MFA avant toute session
-- d'administration (et les sessions d'administrateur émises avant, sans preuve
-- MFA, sont refusées par tous les services).
-- =============================================================================

-- Facteur TOTP d'un compte. Le secret n'est JAMAIS en clair : AES-256-GCM
-- (nonce de 12 octets || chiffré || étiquette de 16 octets), avec la version de
-- la clé qui l'a chiffré (rotation). pending_* : configuration en cours (premier
-- appareil ou remplacement), active seulement après un premier code valide.
CREATE TABLE user_mfa (
  user_id             bigint PRIMARY KEY REFERENCES app_user(id) ON DELETE CASCADE,
  secret_ciphertext   bytea,
  secret_key_version  integer,
  activated_at        timestamptz,
  -- Dernier pas de 30 s accepté : un code (ou un code plus ancien) ne sert qu'une fois.
  last_used_step      bigint NOT NULL DEFAULT -1,
  pending_ciphertext  bytea,
  pending_key_version integer,
  pending_created_at  timestamptz,
  -- Échecs du deuxième facteur, indépendants de ceux du mot de passe.
  failed_attempts     smallint NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
  locked_until        timestamptz,
  created_at          timestamptz NOT NULL DEFAULT now(),
  updated_at          timestamptz NOT NULL DEFAULT now(),
  CONSTRAINT user_mfa_active_complete CHECK (
    (secret_ciphertext IS NULL AND secret_key_version IS NULL AND activated_at IS NULL)
    OR (secret_ciphertext IS NOT NULL AND secret_key_version IS NOT NULL AND activated_at IS NOT NULL)),
  CONSTRAINT user_mfa_pending_complete CHECK (
    (pending_ciphertext IS NULL AND pending_key_version IS NULL AND pending_created_at IS NULL)
    OR (pending_ciphertext IS NOT NULL AND pending_key_version IS NOT NULL AND pending_created_at IS NOT NULL)),
  -- Nonce (12) + étiquette (16) + secret de 20 octets au moins : jamais un secret en clair.
  CONSTRAINT user_mfa_secret_sealed CHECK (secret_ciphertext IS NULL OR octet_length(secret_ciphertext) >= 48),
  CONSTRAINT user_mfa_pending_sealed CHECK (pending_ciphertext IS NULL OR octet_length(pending_ciphertext) >= 48)
);
CREATE INDEX user_mfa_key_version_idx ON user_mfa (secret_key_version);

-- Codes de récupération : empreinte SHA-256 seulement, usage unique (used_at).
CREATE TABLE mfa_recovery_code (
  id         bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id    bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  code_hash  char(64) NOT NULL UNIQUE,
  created_at timestamptz NOT NULL DEFAULT now(),
  used_at    timestamptz
);
CREATE INDEX mfa_recovery_code_user_idx ON mfa_recovery_code (user_id) WHERE used_at IS NULL;

-- Étape MFA d'une connexion : jeton opaque aléatoire (256 bits) remis au
-- navigateur, dont seule l'empreinte SHA-256 est stockée. Courte durée, usage
-- unique, essais comptés ; n'ouvre aucune route métier (ce n'est pas un JWT).
CREATE TABLE mfa_challenge (
  token_hash      char(64) PRIMARY KEY,
  user_id         bigint NOT NULL REFERENCES app_user(id) ON DELETE CASCADE,
  purpose         text NOT NULL CHECK (purpose IN ('verify', 'enroll')),
  created_at      timestamptz NOT NULL DEFAULT now(),
  expires_at      timestamptz NOT NULL,
  used_at         timestamptz,
  failed_attempts smallint NOT NULL DEFAULT 0 CHECK (failed_attempts >= 0),
  CHECK (expires_at > created_at)
);
CREATE INDEX mfa_challenge_user_idx ON mfa_challenge (user_id) WHERE used_at IS NULL;

-- Journal de sécurité des comptes (MFA activé, échecs, codes de récupération,
-- appareil remplacé, réinitialisation exceptionnelle…). Jamais de secret, de
-- code ni de jeton : le type d'événement, un détail rédigé, l'adresse IP.
CREATE TABLE security_event (
  id            bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  user_id       bigint REFERENCES app_user(id) ON DELETE SET NULL,
  actor_user_id bigint REFERENCES app_user(id) ON DELETE SET NULL,
  event_type    text NOT NULL,
  detail        text,
  ip_address    inet,
  created_at    timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX security_event_user_idx ON security_event (user_id, created_at DESC);
