#!/bin/sh
# Enables the Transit engine and creates the BPRR data-encryption key (derived keys bind ciphertext to context).
set -eu
for i in $(seq 1 30); do bao status >/dev/null 2>&1 && break; sleep 1; done
bao secrets list | grep -q '^transit/' || bao secrets enable transit
bao read transit/keys/bprr-iam >/dev/null 2>&1 || bao write -f transit/keys/bprr-iam derived=true type=aes256-gcm96
# Least-privilege policy for the IAM service (production: bind to Kubernetes auth role, not a static token).
bao policy write bprr-iam - <<'POLICY'
path "transit/encrypt/bprr-iam" { capabilities = ["update"] }
path "transit/decrypt/bprr-iam" { capabilities = ["update"] }
POLICY
echo "OpenBao transit ready"
