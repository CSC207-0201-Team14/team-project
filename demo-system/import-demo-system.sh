#!/usr/bin/env sh
# Imports the shared Store demo system configuration into Sentinel's data directory.
# Close Sentinel before running.

set -eu

SCRIPT_DIR=$(CDPATH= cd -- "$(dirname -- "$0")" && pwd)
SOURCE_DIR="$SCRIPT_DIR/sentinel/systems"
DATA_DIR="${1:-$HOME/.sentinel}"
SYSTEMS_DIR="$DATA_DIR/systems"

if [ ! -d "$SOURCE_DIR" ]; then
    echo "Demo system configuration directory not found: $SOURCE_DIR" >&2
    exit 1
fi

mkdir -p "$SYSTEMS_DIR"

imported=0
for file in "$SOURCE_DIR"/*.json; do
    if [ ! -f "$file" ]; then
        continue
    fi
    name=$(basename "$file")
    cp -f "$file" "$SYSTEMS_DIR/$name"
    echo "Imported: $name"
    imported=$((imported + 1))
done

if [ "$imported" -eq 0 ]; then
    echo "No JSON configuration files found in: $SOURCE_DIR" >&2
    exit 1
fi

echo "Done. Imported $imported system configuration(s) into: $SYSTEMS_DIR"
