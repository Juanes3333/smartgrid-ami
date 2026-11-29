#!/usr/bin/env bash
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/../.." && pwd)"
DEST="${AMI_OP_DIST:?Set AMI_OP_DIST to an absolute output directory}"
mkdir -p "$DEST"
cd "$ROOT/src/arquitectura-distribuida/operational"
mvn package
cp target/operational.jar "$DEST/"
cd "$ROOT/src/simulador-ami"
mvn compile
for spec in 'sm SmartMeterSimulator' 'mm MacroMeterSimulator' 'ft FieldTerminalSimulator'; do
 read -r prefix main <<< "$spec"
 jar --create --file "$DEST/$prefix-sim.jar" --main-class "co.edu.icesi.smartgrid.simulator.$main" -C target/classes .
done
