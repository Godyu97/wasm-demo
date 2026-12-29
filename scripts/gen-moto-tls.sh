#!/usr/bin/env bash
set -euo pipefail

# Generates a SAN TLS certificate for MotoRush multiplayer server (https://fedora.local:3457).
# Usage:
#   ./scripts/gen-moto-tls.sh [out_dir]
# Defaults to: crates/server/certs

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
REPO_ROOT="$(cd "$SCRIPT_DIR/.." && pwd)"
OUT_DIR="${1:-$REPO_ROOT/crates/server/certs}"
HOST_FQDN="${MOTO_TLS_HOST:-fedora.local}"
HOST_SHORT="${HOST_FQDN%%.*}"

mkdir -p "$OUT_DIR"

# Collect all global IPv4 addresses (e.g. LAN 192.168.x.x, Tailscale, etc.)
EXTRA_IPS=()
if [[ -n "${MOTO_TLS_LAN_IP:-}" ]]; then
  EXTRA_IPS+=("$MOTO_TLS_LAN_IP")
elif command -v ip >/dev/null 2>&1; then
  while IFS= read -r ip_addr; do
    [[ -n "$ip_addr" && "$ip_addr" != 127.* ]] && EXTRA_IPS+=("$ip_addr")
  done < <(ip -4 -o addr show scope global 2>/dev/null | awk '{print $4}' | cut -d/ -f1 | sort -u)
fi

CRT_PATH="$OUT_DIR/fedora.local.crt"
KEY_PATH="$OUT_DIR/fedora.local.key"
CA_CRT="$OUT_DIR/ca.crt"
CA_KEY="$OUT_DIR/ca.key"

if command -v mkcert >/dev/null 2>&1; then
  echo "[gen-moto-tls] Using mkcert..."
  SANS=("$HOST_FQDN" "$HOST_SHORT" "localhost" "127.0.0.1" "::1" "${EXTRA_IPS[@]}")
  mkcert -cert-file "$CRT_PATH" -key-file "$KEY_PATH" "${SANS[@]}"
  chmod 600 "$KEY_PATH"
  echo "[gen-moto-tls] Generated:"
  echo "  CERT: $CRT_PATH"
  echo "  KEY:  $KEY_PATH"
  echo "  CA:   $(mkcert -CAROOT)/rootCA.pem"
  exit 0
fi

if ! command -v openssl >/dev/null 2>&1; then
  echo "[gen-moto-tls] ERROR: Neither mkcert nor openssl is installed." >&2
  exit 1
fi

echo "[gen-moto-tls] Using openssl to generate Local Dev CA + SAN cert in $OUT_DIR..."

if [[ ! -f "$CA_CRT" || ! -f "$CA_KEY" ]]; then
  openssl req -x509 -new -nodes -newkey rsa:2048 \
    -sha256 -days 1825 \
    -keyout "$CA_KEY" -out "$CA_CRT" \
    -subj "/CN=MotoRush Local Dev CA ($HOST_FQDN)"
  chmod 600 "$CA_KEY"
fi

EXT_FILE="$OUT_DIR/leaf.ext"
{
  echo "authorityKeyIdentifier=keyid,issuer"
  echo "basicConstraints=CA:FALSE"
  echo "keyUsage = digitalSignature, keyEncipherment"
  echo "extendedKeyUsage = serverAuth"
  echo "subjectAltName = @alt_names"
  echo "[alt_names]"
  echo "DNS.1 = $HOST_FQDN"
  echo "DNS.2 = $HOST_SHORT"
  echo "DNS.3 = localhost"
  echo "IP.1 = 127.0.0.1"
  echo "IP.2 = ::1"
  idx=3
  for ip_addr in "${EXTRA_IPS[@]}"; do
    echo "IP.$idx = $ip_addr"
    idx=$((idx + 1))
  done
} > "$EXT_FILE"

CSR_FILE="$OUT_DIR/fedora.local.csr"

openssl req -new -nodes -newkey rsa:2048 \
  -keyout "$KEY_PATH" -out "$CSR_FILE" \
  -subj "/CN=$HOST_FQDN"

openssl x509 -req -in "$CSR_FILE" \
  -CA "$CA_CRT" -CAkey "$CA_KEY" -CAcreateserial \
  -out "$CRT_PATH" -days 825 -sha256 -extfile "$EXT_FILE"

chmod 600 "$KEY_PATH"
rm -f "$CSR_FILE"

echo "[gen-moto-tls] Generated:"
echo "  CA:   $CA_CRT"
echo "  CERT: $CRT_PATH"
echo "  KEY:  $KEY_PATH"
echo "  SANs: $HOST_FQDN, $HOST_SHORT, localhost, 127.0.0.1, ::1${EXTRA_IPS:+, ${EXTRA_IPS[*]}}"
echo ""
echo "To trust on LAN devices:"
echo "  - Linux/Chrome: certutil -d sql:\$HOME/.pki/nssdb -A -t 'C,,' -n 'MotoRush Dev CA' -i '$CA_CRT'"
echo "  - macOS:        sudo security add-trusted-cert -d -r trustRoot -k /Library/Keychains/System.keychain '$CA_CRT'"
echo "  - iOS/Android:  Install '$CA_CRT' as a CA certificate, or visit https://$HOST_FQDN:3457/health once and accept."
