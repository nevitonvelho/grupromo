#!/bin/sh
# Cria um banco e um usuário dedicados para a Evolution API, isolados do banco do Grupromo.
# Executado apenas na primeira inicialização do volume do PostgreSQL.
set -eu

psql -v ON_ERROR_STOP=1 \
  --username "$POSTGRES_USER" --dbname "$POSTGRES_DB" \
  -v evo_user="$EVOLUTION_DB_USER" \
  -v evo_pass="$EVOLUTION_DB_PASSWORD" \
  -v evo_db="$EVOLUTION_DB_NAME" <<'EOSQL'
SELECT format('CREATE ROLE %I LOGIN PASSWORD %L', :'evo_user', :'evo_pass') \gexec
SELECT format('CREATE DATABASE %I OWNER %I', :'evo_db', :'evo_user') \gexec
SELECT format('REVOKE ALL ON DATABASE %I FROM PUBLIC', :'evo_db') \gexec
EOSQL
