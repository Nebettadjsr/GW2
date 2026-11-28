#!/bin/bash
# Runs once, only on an EMPTY PostgreSQL data directory (docker-entrypoint-initdb.d); an existing volume is
# never modified. Creates the least-privilege application role the backend connects with. The password comes
# from GW2_STACK_APP_DB_PASSWORD (forwarded as GW2_APP_DB_PASSWORD); no secret is written in this file.
set -euo pipefail

: "${GW2_APP_DB_USER:?GW2_APP_DB_USER must be set}"
: "${GW2_APP_DB_PASSWORD:?GW2_APP_DB_PASSWORD must be set to a non-empty secret}"
if [ "$GW2_APP_DB_USER" = "$POSTGRES_USER" ]; then
  echo "The application role must differ from the bootstrap role $POSTGRES_USER" >&2
  exit 1
fi

psql -v ON_ERROR_STOP=1 \
  -v app_user="$GW2_APP_DB_USER" -v app_password="$GW2_APP_DB_PASSWORD" -v app_db="$POSTGRES_DB" \
  --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" <<'SQL'
CREATE ROLE :"app_user" LOGIN NOSUPERUSER NOCREATEDB NOCREATEROLE NOREPLICATION NOBYPASSRLS
  PASSWORD :'app_password';
GRANT CONNECT, TEMPORARY ON DATABASE :"app_db" TO :"app_user";
-- Flyway creates and owns the application tables in the public schema.
GRANT USAGE, CREATE ON SCHEMA public TO :"app_user";
SQL
