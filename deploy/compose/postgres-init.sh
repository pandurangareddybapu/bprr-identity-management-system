#!/bin/bash
# Creates separate databases and least-privilege owners for BPRR and Keycloak (no shared schemas).
set -euo pipefail
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" <<SQL
CREATE ROLE bprr_iam LOGIN PASSWORD '${IAM_DB_PASSWORD}';
CREATE DATABASE bprr_iam OWNER bprr_iam;
CREATE ROLE keycloak LOGIN PASSWORD '${KEYCLOAK_DB_PASSWORD}';
CREATE DATABASE keycloak OWNER keycloak;
SQL
