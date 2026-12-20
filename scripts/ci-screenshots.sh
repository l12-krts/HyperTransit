#!/usr/bin/env bash
# Pulls the screenshots that the "iOS screenshots" workflow printed into its log
# and decodes them into build/screenshots/<run-id>/.
# Usage: scripts/ci-screenshots.sh [run-id]   (default: the latest run)
set -euo pipefail
cd "$(dirname "$0")/.."
run="${1:-$(gh run list --workflow screenshots.yml -L 1 --json databaseId --jq '.[0].databaseId')}"
out="build/screenshots/$run"
mkdir -p "$out"
gh run view "$run" --log | python3 -c '
import base64, re, sys, os
out = sys.argv[1]; name = None; buf = []
for line in sys.stdin:
    # gh log lines: <job>\t<step>\t<timestamp> <text>
    text = line.rstrip("\n").split("\t", 2)[-1]
    text = text.split(" ", 1)[1] if re.match(r"^\d{4}-\d\d-\d\dT", text) else text
    if m := re.match(r"=====BEGIN (.+)=====$", text): name, buf = m.group(1), []
    elif name and text == f"=====END {name}=====":
        open(os.path.join(out, os.path.basename(name)), "wb").write(base64.b64decode("".join(buf)))
        print(os.path.join(out, os.path.basename(name))); name = None
    elif name: buf.append(text.strip())
' "$out"
