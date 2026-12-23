#!/usr/bin/env bash
set -euo pipefail

: "\${SUPABASE_DB_URL:?Set SUPABASE_DB_URL to a read-only Find Your Train connection string.}"
case "$SUPABASE_DB_URL" in
  *iqkglamxzvjgjuntojgg*) ;;
  *)
    echo "Refusing snapshot export: connection string does not identify project iqkglamxzvjgjuntojgg." >&2
    exit 2
    ;;
esac

command -v psql >/dev/null
command -v gzip >/dev/null
command -v sha256sum >/dev/null

ROOT="$(cd "$(dirname "$0")/.." && pwd)"
OUT_DIR="$ROOT/build/verified-towers-snapshot"
if [ "$#" -gt 0 ]; then OUT_DIR="$1"; fi
SNAPSHOT_VERSION="\${FYTT_SNAPSHOT_VERSION:-1}"
case "$SNAPSHOT_VERSION" in
  ''|*[!0-9]*|0)
    echo "FYTT_SNAPSHOT_VERSION must be a positive integer." >&2
    exit 2
    ;;
esac

mkdir -p "$OUT_DIR"
PLAIN_FILE="$OUT_DIR/verified_towers.json"
GZIP_FILE="$OUT_DIR/verified_towers.json.gz"

PGOPTIONS="\${PGOPTIONS:-} -c default_transaction_read_only=on" \
  psql "$SUPABASE_DB_URL" --no-psqlrc --set ON_ERROR_STOP=1 --tuples-only --no-align \
    --file "$ROOT/supabase/scripts/export_verified_towers_snapshot.sql" > "$PLAIN_FILE"

gzip --no-name --best --stdout "$PLAIN_FILE" > "$GZIP_FILE"
SHA256="$(sha256sum "$GZIP_FILE" | awk '{print $1}')"
SIZE_BYTES="$(wc -c < "$GZIP_FILE" | tr -d ' ')"

cat > "$OUT_DIR/verified_towers_manifest.json" <<EOF
{
  "schema_version": 1,
  "verified_towers_snapshot_version": $SNAPSHOT_VERSION,
  "verified_towers_snapshot_sha256": "$SHA256",
  "verified_towers_snapshot_size_bytes": $SIZE_BYTES,
  "verified_towers_snapshot_url": "https://iqkglamxzvjgjuntojgg.supabase.co/storage/v1/object/public/fytt-public-assets/snapshots/verified_towers/v$SNAPSHOT_VERSION/$SHA256/verified_towers.json.gz"
}
EOF

rm -f "$PLAIN_FILE"
printf 'Snapshot packaged: %s (%s bytes, sha256=%s)\n' "$GZIP_FILE" "$SIZE_BYTES" "$SHA256"
