#!/usr/bin/env sh
# Clears Sentinel historical data (observations, incidents, and recovery records)
# while preserving saved system configurations. Close Sentinel before running.

set -eu

DATA_DIR="${1:-$HOME/.sentinel}"

for name in observations incidents recovery; do
    dir="$DATA_DIR/$name"
    if [ ! -d "$dir" ]; then
        echo "Skip (not found): $dir"
        continue
    fi

    find "$dir" -mindepth 1 -delete
    echo "Cleared: $dir"
done

echo "Done. System configurations preserved at: $DATA_DIR/systems"
