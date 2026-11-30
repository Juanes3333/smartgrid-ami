#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../../.." && pwd)"
DEST=${BENCH_MONO_JARS:?absolute jar directory}; mkdir -p "$DEST"; DEST=$(cd "$DEST" && pwd)
(cd "$ROOT/src/analitica-r7" && mvn install)
(cd "$ROOT/src/monolito-base" && mvn package dependency:copy-dependencies -DincludeScope=runtime -DoutputDirectory="$DEST" && cp target/monolito-base-0.1.0-SNAPSHOT.jar "$DEST/")
