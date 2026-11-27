#!/bin/sh
# =============================================================================
# Tests des scripts de docker/secrets (génération, contrôle, rotations), sans
# Docker : sh docker/tests/secrets-scripts.test.sh
# Bcrypt réel par BcryptForTests.java (spring-security-crypto du cache Maven).
# Dossiers temporaires hors du dépôt ; aucune valeur n'est affichée.
# =============================================================================
set -u
HERE=$(cd "$(dirname "$0")" && pwd)
SCRIPTS=$(cd "$HERE/../secrets" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
PASSED=0
FAILED=0
SKIPPED=0
ok()   { PASSED=$((PASSED + 1)); echo "ok    $1"; }
ko()   { FAILED=$((FAILED + 1)); echo "ECHEC $1"; }
skip() { SKIPPED=$((SKIPPED + 1)); echo "saute $1"; }
expect() { if eval "$2"; then ok "$1"; else ko "$1"; fi; }

JAR=$(find "${HOME}/.m2/repository/org/springframework/security/spring-security-crypto" -name '*.jar' 2>/dev/null | sort | tail -1)
if [ -z "$JAR" ] || ! command -v java >/dev/null || ! command -v openssl >/dev/null; then
  echo "java, openssl ou spring-security-crypto introuvable : tests sautés"; exit 0
fi
export LABECO_BCRYPT_CMD="java -cp '$JAR' '$HERE/BcryptForTests.java' hash 4"
verify() { java -cp "$JAR" "$HERE/BcryptForTests.java" check "$2" < "$1"; } # verify <fichier secret> <fichier hachages>

WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
DIR="$WORK/secrets"

# --- generate-secrets.sh -------------------------------------------------------
out=$(sh "$SCRIPTS/generate-secrets.sh" "$DIR" 2>&1)
expect "generation : code 0" "[ $? -eq 0 ]"
for name in postgres_password redis_password grafana_admin_password catalog_service_secret order_service_secret \
            catalog_service_secret_hash order_service_secret_hash jwt_private_key smtp_password gemini_api_key; do
  [ -f "$DIR/$name" ] || ko "generation : $name absent"
done
ok "generation : les 10 fichiers existent"
expect "generation : secrets aleatoires de 48 caracteres" "[ \$(wc -c < '$DIR/postgres_password') -eq 48 ] && [ \$(wc -c < '$DIR/redis_password') -eq 48 ]"
expect "generation : secret de service de 64 caracteres" "[ \$(wc -c < '$DIR/catalog_service_secret') -eq 64 ]"
expect "generation : catalog et order distincts" "! cmp -s '$DIR/catalog_service_secret' '$DIR/order_service_secret'"
expect "generation : hachage catalog verifie le secret catalog" "verify '$DIR/catalog_service_secret' '$DIR/catalog_service_secret_hash'"
expect "generation : hachage order ne verifie PAS le secret catalog" "! verify '$DIR/catalog_service_secret' '$DIR/order_service_secret_hash'"
expect "generation : cle RSA PKCS#8 de 3072 bits" "head -1 '$DIR/jwt_private_key' | grep -q 'BEGIN PRIVATE KEY' && openssl pkey -in '$DIR/jwt_private_key' -noout -text 2>/dev/null | head -1 | grep -q '3072 bit'"
expect "generation : smtp_password et gemini_api_key vides, a remplir" "[ ! -s '$DIR/smtp_password' ] && [ ! -s '$DIR/gemini_api_key' ]"
leak=0
for name in postgres_password redis_password catalog_service_secret order_service_secret grafana_admin_password; do
  printf '%s' "$out" | grep -qF -- "$(cat "$DIR/$name")" && leak=1
done
expect "generation : aucune valeur dans la sortie" "[ $leak -eq 0 ]"

before=$(cat "$DIR"/*_password "$DIR"/*_secret* "$DIR/jwt_private_key" | openssl dgst -sha256)
sh "$SCRIPTS/generate-secrets.sh" "$DIR" >/dev/null 2>&1
after=$(cat "$DIR"/*_password "$DIR"/*_secret* "$DIR/jwt_private_key" | openssl dgst -sha256)
expect "generation relancee : aucun fichier existant reecrit" "[ '$before' = '$after' ]"

mkdir -p "$REPO/docker/.test-secrets-non-ignores"
sh "$SCRIPTS/generate-secrets.sh" "$REPO/docker/.test-secrets-non-ignores" >/dev/null 2>&1
code=$?
expect "generation dans le depot, dossier non ignore par git : refusee" "[ $code -eq 1 ] && [ ! -e '$REPO/docker/.test-secrets-non-ignores/postgres_password' ]"
rm -rf "$REPO/docker/.test-secrets-non-ignores"

# --- check-secrets.sh ------------------------------------------------------------
chmod 700 "$DIR" 2>/dev/null
out=$(sh "$SCRIPTS/check-secrets.sh" "$DIR" 2>&1)
code=$?
if [ "$(stat -c '%a' "$DIR")" = "700" ]; then
  expect "controle d'un dossier genere : conforme" "[ $code -eq 0 ]"
else
  # NTFS : les droits POSIX ne s'appliquent pas ; tous les autres contrôles doivent passer.
  others=$(printf '%s\n' "$out" | grep '^ECHEC' | grep -v 'dossier en')
  expect "controle d'un dossier genere : conforme hors droits POSIX (NTFS)" "[ -z \"\$others\" ]"
fi
expect "controle : garde infra et monitoring passes" "printf '%s' \"\$out\" | grep -q 'ok    garde infra' && printf '%s' \"\$out\" | grep -q 'ok    garde monitoring'"
mkdir -p "$WORK/dev"
cp "$REPO"/docker/dev-secrets/*_password "$REPO"/docker/dev-secrets/*_secret* "$REPO"/docker/dev-secrets/gemini_api_key \
   "$REPO"/docker/dev-secrets/jwt_private_key "$WORK/dev/"
out=$(sh "$SCRIPTS/check-secrets.sh" "$WORK/dev" 2>&1)
expect "controle des secrets de developpement : refuses pour la production" "[ $? -eq 1 ] && printf '%s' \"\$out\" | grep -q 'ECHEC garde infra'"

# --- rotate-jwt-key.sh -------------------------------------------------------------
old_pub=$(openssl pkey -in "$DIR/jwt_private_key" -pubout 2>/dev/null)
out=$(sh "$SCRIPTS/rotate-jwt-key.sh" "$DIR" 2>&1)
expect "rotation RSA : code 0" "[ $? -eq 0 ]"
new_pub=$(openssl pkey -in "$DIR/jwt_private_key" -pubout 2>/dev/null)
published=$(ls "$DIR"/jwt-previous/jwt-public-*.pem 2>/dev/null | head -1)
expect "rotation RSA : nouvelle cle differente" "[ \"\$old_pub\" != \"\$new_pub\" ]"
expect "rotation RSA : ancienne cle PUBLIQUE publiee dans jwt-previous" "[ -n '$published' ] && [ \"\$(cat '$published')\" = \"\$old_pub\" ]"
expect "rotation RSA : jwt-previous ne contient aucune cle privee" "! grep -q 'PRIVATE' '$DIR'/jwt-previous/*"
expect "rotation RSA : ancienne cle privee gardee pour le retour arriere" "ls '$DIR'/jwt_private_key.previous-* >/dev/null 2>&1"
expect "rotation RSA : aucune cle dans la sortie" "! printf '%s' \"\$out\" | grep -q 'BEGIN\\|MII'"

# --- rotate-service-secret.sh ------------------------------------------------------
cp "$DIR/catalog_service_secret" "$WORK/old_secret"
sh "$SCRIPTS/rotate-service-secret.sh" "$DIR" catalog prepare >/dev/null 2>&1
expect "rotation OAuth2 prepare : deux hachages" "[ \$(grep -c . '$DIR/catalog_service_secret_hash') -eq 2 ]"
expect "rotation OAuth2 prepare : l'ancien secret passe encore" "verify '$WORK/old_secret' '$DIR/catalog_service_secret_hash'"
expect "rotation OAuth2 prepare : le nouveau secret passe deja" "verify '$DIR/.catalog_service_secret.next' '$DIR/catalog_service_secret_hash'"
expect "rotation OAuth2 prepare : le service garde l'ancien secret" "cmp -s '$WORK/old_secret' '$DIR/catalog_service_secret'"
sh "$SCRIPTS/rotate-service-secret.sh" "$DIR" catalog prepare >/dev/null 2>&1
expect "rotation OAuth2 : seconde preparation refusee" "[ $? -eq 1 ]"
sh "$SCRIPTS/rotate-service-secret.sh" "$DIR" catalog switch >/dev/null 2>&1
expect "rotation OAuth2 switch : le service a le nouveau secret" "! cmp -s '$WORK/old_secret' '$DIR/catalog_service_secret' && verify '$DIR/catalog_service_secret' '$DIR/catalog_service_secret_hash'"
sh "$SCRIPTS/rotate-service-secret.sh" "$DIR" catalog finish >/dev/null 2>&1
expect "rotation OAuth2 finish : un seul hachage" "[ \$(grep -c . '$DIR/catalog_service_secret_hash') -eq 1 ]"
expect "rotation OAuth2 finish : l'ancien secret ne passe plus" "! verify '$WORK/old_secret' '$DIR/catalog_service_secret_hash'"
expect "rotation OAuth2 finish : le nouveau passe" "verify '$DIR/catalog_service_secret' '$DIR/catalog_service_secret_hash'"
out=$(sh "$SCRIPTS/check-secrets.sh" "$DIR" 2>&1)
expect "apres les rotations : garde infra toujours satisfait" "printf '%s' \"\$out\" | grep -q 'ok    garde infra'"

# --- Cle du MFA (mfa_encryption_keys) et rotate-mfa-key.sh -------------------------------
mfa_bytes() { sed 's/^v[0-9]*://; s/,.*$//' "$1" | openssl base64 -d -A 2>/dev/null | wc -c | tr -d ' '; }
expect "MFA : cle generee, v1:<base64 de 32 octets>" "grep -Eq '^v1:[A-Za-z0-9+/]{43}=$' '$DIR/mfa_encryption_keys' && [ \$(mfa_bytes '$DIR/mfa_encryption_keys') = 32 ]"
expect "MFA : check-secrets accepte la cle generee" "printf '%s' \"\$out\" | grep -q 'ok    cles MFA'"
cp "$DIR/mfa_encryption_keys" "$WORK/mfa_v1"
sh "$SCRIPTS/rotate-mfa-key.sh" "$DIR" >/dev/null 2>&1
expect "MFA rotation : nouvelle cle v2 en tete, v1 gardee derriere" "grep -Eq '^v2:[^,]+,v1:' '$DIR/mfa_encryption_keys' && grep -qF \"\$(cat '$WORK/mfa_v1')\" '$DIR/mfa_encryption_keys'"
out=$(sh "$SCRIPTS/check-secrets.sh" "$DIR" 2>&1)
expect "MFA rotation : check-secrets accepte deux versions" "printf '%s' \"\$out\" | grep -q 'ok    cles MFA : versions 2 1'"
sh "$SCRIPTS/rotate-mfa-key.sh" "$DIR" --retirer >/dev/null 2>&1
expect "MFA rotation --retirer : seule v2 reste" "grep -Eq '^v2:[^,]+$' '$DIR/mfa_encryption_keys'"
expect "MFA rotation : aucune cle affichee" "! sh '$SCRIPTS/rotate-mfa-key.sh' '$DIR' 2>&1 | grep -qF \"\$(sed 's/^v[0-9]*://; s/,.*//' '$DIR/mfa_encryption_keys')\""
cp "$DIR/mfa_encryption_keys" "$WORK/mfa_ok"
printf '%s' "$(cat "$REPO/docker/dev-secrets/mfa_encryption_keys")" > "$DIR/mfa_encryption_keys"
out=$(sh "$SCRIPTS/check-secrets.sh" "$DIR" 2>&1)
expect "MFA : cle de developpement refusee" "printf '%s' \"\$out\" | grep -q 'ECHEC mfa_encryption_keys'"
printf 'v1:%s' "$(openssl rand -base64 16 | tr -d '\r\n')" > "$DIR/mfa_encryption_keys"
out=$(sh "$SCRIPTS/check-secrets.sh" "$DIR" 2>&1)
expect "MFA : cle de 128 bits refusee" "printf '%s' \"\$out\" | grep -q 'ECHEC mfa_encryption_keys'"
cp "$WORK/mfa_ok" "$DIR/mfa_encryption_keys"

echo
echo "$PASSED reussi(s), $FAILED echec(s), $SKIPPED saute(s)"
[ "$FAILED" -eq 0 ]
