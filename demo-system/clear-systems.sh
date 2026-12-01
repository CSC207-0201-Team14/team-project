#!/usr/bin/env sh
# Clears all saved Sentinel system configurations while preserving historical data.
# Close Sentinel before running.

set -eu

DATA_DIR="${1:-$HOME/.sentinel}"
SYSTEMS_DIR="$DATA_DIR/systems"

if [ ! -d "$SYSTEMS_DIR" ]; then
    echo "Skip (not found): $SYSTEMS_DIR"
    exit 0
fi

find "$SYSTEMS_DIR" -mindepth 1 -delete
echo "Done. Cleared all system configurations in: $SYSTEMS_DIR"
