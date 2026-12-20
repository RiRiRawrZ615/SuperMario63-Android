#!/bin/sh
# Fetch the Super Mario 63 game file that this client wraps.
#
# The SWF is deliberately NOT redistributed in the public repository, for
# legal reasons: Super Mario 63 is a non-commercial fangame by Runouw whose
# graphics, characters and audio are subject to copyright by Nintendo Company
# Ltd, HAL Laboratory and Sora Ltd, published without an explicit open-source
# license. Each user pulls the game from Runouw's own public repository and
# keeps it outside version control.
#
# Usage: sh tools/fetch-game.sh   (idempotent)
set -e
DEST="$(dirname "$0")/../game/Super_Mario_63_2010.swf"
if [ -f "$DEST" ]; then
    echo "game already present: $DEST"
    exit 0
fi
URL="https://raw.githubusercontent.com/runouw/Super-Mario-63/master/Publish/Super_Mario_63_2010.swf"
echo "fetching $URL"
curl -fL --retry 3 -o "$DEST" "$URL"
echo "saved to $DEST ($(wc -c < "$DEST") bytes)"