#!/bin/bash
# Une base par service : aucun service ne peut lire les tables d'un autre.
set -e

for db in identity catalog pricing inventory order quote billing; do
  psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<-SQL
    CREATE DATABASE labeco_$db;
    GRANT ALL PRIVILEGES ON DATABASE labeco_$db TO $POSTGRES_USER;
SQL
  echo "base creee : labeco_$db"
done
