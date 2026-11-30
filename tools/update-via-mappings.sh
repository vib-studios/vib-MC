#!/usr/bin/env sh
set -eu

ROOT=$(CDPATH= cd -- "$(dirname -- "$0")/.." && pwd)
TARGET="$ROOT/src/main/resources/vendored/viaversion-mappings"
URL=https://github.com/ViaVersion/ViaVersion.git
# Pinned upstream commit; override deliberately with VIA_REF=<ref>.
: "${VIA_REF:=889873f5e8bb543b8580e800d69a57b47f0fd1e1}"

if ! git -C "$TARGET" rev-parse --is-inside-work-tree >/dev/null 2>&1; then
    rm -rf "$TARGET"
    git clone --quiet --depth 1 --filter=blob:none --sparse "$URL" "$TARGET"
fi

# Check out the requested upstream ref even when an older clone is reused.
git -C "$TARGET" fetch --quiet --depth 1 origin "$VIA_REF"
git -C "$TARGET" checkout --quiet --detach FETCH_HEAD

# Keep only the compiled mapping NBT/JSON data from ViaVersion.
git -C "$TARGET" sparse-checkout init --no-cone
git -C "$TARGET" sparse-checkout set \
    '/common/src/main/resources/assets/viaversion/data/'
git -C "$TARGET" checkout --quiet

SRC="$TARGET/common/src/main/resources/assets/viaversion/data"
if [ ! -d "$SRC" ]; then
    printf 'error: ViaVersion data directory not found: %s (ref %s)\n' "$SRC" "$VIA_REF" >&2
    exit 1
fi

# Stage assets before replacing the vendored directory so a missing upstream
# path or file type can never leave an empty bundle behind.
STAGE=$(mktemp -d "${TMPDIR:-/tmp}/vibmc-via-mappings.XXXXXX")
trap 'rm -rf "$STAGE"' 0 1 2 3 15

for pattern in '*.nbt' '*.json'; do
    count=0
    for file in "$SRC"/$pattern; do
        [ -f "$file" ] || continue
        cp -- "$file" "$STAGE"/
        count=$((count + 1))
    done
    if [ "$count" -eq 0 ]; then
        printf 'error: no %s files found in %s (ref %s)\n' "$pattern" "$SRC" "$VIA_REF" >&2
        exit 1
    fi
done

VIA_COMMIT=$(git -C "$TARGET" rev-parse HEAD)
printf 'ViaVersion commit: %s\n' "$VIA_COMMIT"
rm -rf "$TARGET"
mkdir -p "$TARGET"
cp "$STAGE"/* "$TARGET"/
{
    printf '{"upstream":"%s","commit":"%s","files":{' "$URL" "$VIA_COMMIT"
    first=1
    for file in "$TARGET"/*; do
        [ -f "$file" ] || continue
        name=${file##*/}
        [ "$name" = "provenance.json" ] && continue
        sum=$(sha256sum "$file" | cut -d' ' -f1)
        [ "$first" -eq 1 ] || printf ','
        printf '"%s":"%s"' "$name" "$sum"
        first=0
    done
    printf '}}\n'
} > "$TARGET/provenance.json"
printf 'viaversion-mappings %s (upstream ref %s, copied from %s)\n' \
    "$VIA_COMMIT" "$VIA_REF" "$SRC"
