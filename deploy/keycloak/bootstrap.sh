#!/usr/bin/env bash
# One-time Keycloak bootstrap for a BPRR environment, using Keycloak's own admin CLI (kcadm.sh).
#  1. Creates the confidential service client "bprr-iam-admin" in the master realm. BPRR uses it to create
#     tenant realms and manage clients/users through the Admin REST API, so it needs realm-administration
#     rights. Its secret is printed once: store it in OpenBao / a Kubernetes secret, never in Git.
#  2. Creates the first platform operator in the bprr-platform realm (password entered interactively,
#     temporary, with mandatory OTP enrolment).
# Usage: KEYCLOAK_URL=http://localhost:8180 ./bootstrap.sh   (prompts for the bootstrap admin password)
set -euo pipefail
KEYCLOAK_URL=${KEYCLOAK_URL:-http://localhost:8180}
KC_CONTAINER=${KC_CONTAINER:-bprr-iam-keycloak-1}
kcadm() { docker exec -i "$KC_CONTAINER" /opt/keycloak/bin/kcadm.sh "$@"; }

read -r -s -p "Keycloak bootstrap admin password: " ADMIN_PW; echo
kcadm config credentials --server http://localhost:8180 --realm master --user bootstrap-admin --password "$ADMIN_PW"

if ! kcadm get clients -r master -q clientId=bprr-iam-admin --fields id | grep -q '"id"'; then
  kcadm create clients -r master -s clientId=bprr-iam-admin -s enabled=true -s publicClient=false \
    -s serviceAccountsEnabled=true -s standardFlowEnabled=false -s directAccessGrantsEnabled=false \
    -s 'attributes."access.token.lifespan"=300'
  kcadm add-roles -r master --uusername service-account-bprr-iam-admin --rolename admin
fi
CID=$(kcadm get clients -r master -q clientId=bprr-iam-admin --fields id --format csv --noquotes)
SECRET=$(kcadm create "clients/$CID/client-secret" -r master -o --fields value --format csv --noquotes)
echo "bprr-iam-admin client secret (store securely as IAM_KEYCLOAK_ADMIN_CLIENT_SECRET): $SECRET"

read -r -p "Platform operator email: " OP_EMAIL
read -r -s -p "Temporary password for $OP_EMAIL: " OP_PW; echo
kcadm create users -r bprr-platform -s username="$OP_EMAIL" -s email="$OP_EMAIL" -s enabled=true \
  -s 'requiredActions=["CONFIGURE_TOTP","UPDATE_PASSWORD"]' || true
kcadm set-password -r bprr-platform --username "$OP_EMAIL" --new-password "$OP_PW" --temporary
kcadm add-roles -r bprr-platform --uusername "$OP_EMAIL" --rolename platform-operator
echo "Platform operator $OP_EMAIL created. Sign in at the portal using organisation 'platform'."
