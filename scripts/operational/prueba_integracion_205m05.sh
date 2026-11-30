#!/usr/bin/env bash
# =============================================================================
# Prueba de integración del tiempo real distribuido (Persona 3) en 205m05:
# RabbitMQ + BD histórica (r7_stack.sh) + stack operativo (compose.operational.yml):
# gateway, persistencia, 3 workers y BD operativa; luego los 3 simuladores, el
# journal, la idempotencia y un datagrama inválido. Reúne estado de contenedores,
# /metrics, colas, conteos en la BD y logs, y al final lo baja todo (incluida la
# BD de prueba). Credenciales al azar, solo en memoria de este proceso.
#
# Uso (en 205m05): bash scripts/operacional/prueba_integracion_205m05.sh > runtime/prueba_integracion/salida.out 2>&1
#   Usa dist/distribuida-r7/ (compose.r7.yml, compose.operational.yml, rabbitmq-definitions.json)
#   y dist/operacional/ (operational.jar, sm-sim.jar, mm-sim.jar, ft-sim.jar).
# =============================================================================
set -uo pipefail
# Carpeta del equipo en 205m05: se busca hacia arriba la que tiene dist/ y config/ (o se da con AMI_TEAM_DIR).
team_dir() { local d; d="$(cd "$(dirname "$0")" && pwd)"; while [ "$d" != / ]; do [ -d "$d/dist" ] && [ -d "$d/config" ] && { echo "$d"; return 0; }; d="$(dirname "$d")"; done; return 1; }
TEAM="${AMI_TEAM_DIR:-$(team_dir)}" || { echo "No se encontró la carpeta del equipo (con dist/ y config/); defina AMI_TEAM_DIR" >&2; exit 1; }
DIST_R7="$TEAM/dist/distribuida-r7"; DIST_OP="$TEAM/dist/operacional"; MONOJARS="$TEAM/dist/monojars"; R7_STACK="$TEAM/scripts/r7/r7_stack.sh"
cd "$TEAM"
rnd() { head -c 24 /dev/urandom | od -An -tx1 | tr -dc '0-9a-f'; }
export AMI_RABBIT_USER=ami_r7 AMI_RABBIT_PASSWORD="$(rnd)" AMI_HISTDB_PASSWORD="$(rnd)" AMI_OP_DB_PASSWORD="$(rnd)"
export AMI_OP_DIST="$DIST_OP" R7_DIST_DIR="$DIST_R7" R7_UID="$(id -u)" R7_GID="$(id -g)"
C=(docker compose -p ami-r7 -f "$DIST_R7/compose.r7.yml" -f "$DIST_R7/compose.operational.yml")
OPS=(operational-db operational-persistence gateway telemetry-worker critical-event-worker field-report-worker)
GW=http://127.0.0.1:38081; PS=http://127.0.0.1:38082
J="$TEAM/runtime/prueba_integracion/journal"; rm -rf "$J"; mkdir -p "$(dirname "$J")"
step() { echo; echo "================ $* ($(date +%T))"; }
cleanup() {
  step "Bajar el stack (operativo + R7) y borrar la BD de prueba"
  "${C[@]}" down -v 2>&1 | tail -3
  docker ps -a --format '{{.Names}}' | grep ami-r7 || echo "sin contenedores ami-r7"
}
trap cleanup EXIT

step "0. Artefactos"
for f in "$DIST_OP"/operational.jar "$DIST_OP"/sm-sim.jar "$DIST_OP"/mm-sim.jar "$DIST_OP"/ft-sim.jar; do echo "$f $(stat -c %s "$f") B sha256=$(sha256sum "$f" | cut -c1-16)"; done
echo "clases en operational.jar: $(unzip -l "$DIST_OP/operational.jar" | grep -c 'smartgrid/operational/.*class')"
echo "carga: $(uptime)"

step "1. RabbitMQ + BD histórica"
DIST_DIR="$DIST_R7" bash "$R7_STACK" up || exit 1

step "2. Stack operativo"
"${C[@]}" up -d "${OPS[@]}" 2>&1 | grep -v -E "Running|Waiting" | tail -12
for i in $(seq 1 60); do curl -fs "$GW/health" >/dev/null && curl -fs "$PS/metrics" >/dev/null && break; sleep 2; done
echo "gateway /health: $(curl -s "$GW/health")"
echo "persistencia /metrics: $(curl -s "$PS/metrics")"

step "3. Estado de los contenedores"
"${C[@]}" ps --format 'table {{.Name}}\t{{.Status}}\t{{.Ports}}'

step "4. Simuladores (sm y mm en paralelo, 2 rondas cada 10 s, sm con alarmas; ft 1 reporte)"
java -jar "$DIST_OP"/sm-sim.jar "$GW/telemetry" 2 10 "$J/sm/pending.journal" alarms > "$J.sm.log" 2>&1 &
p1=$!
java -jar "$DIST_OP"/mm-sim.jar "$GW/telemetry" 2 10 "$J/mm/pending.journal" > "$J.mm.log" 2>&1 &
p2=$!
java -jar "$DIST_OP"/ft-sim.jar "$GW/field-reports" 1 10 "$J/ft/pending.journal" > "$J.ft.log" 2>&1
wait $p1 $p2
for r in sm mm ft; do echo "-- $r: $(grep -c . "$J.$r.log") líneas; $(grep confirmed= "$J.$r.log" | tail -1)"; grep -v confirmed= "$J.$r.log" | sort | uniq -c | head -3; done
for i in $(seq 1 30); do
  q=$(docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q list_queues name messages | awk '$1 ~ /Telemetry|Critical|FieldReport/ {s += $2} END {print s + 0}')
  [ "$q" = 0 ] && break; sleep 2
done
echo "colas operativas vacías tras $((i * 2)) s"

step "5. /metrics de la persistencia"
curl -s "$PS/metrics"; echo
echo "Esperado: telemetry = 2 rondas × (640 sm + 80 mm) = 1440; alerts = 5 (4 alarmas de la ronda 1 + 1 del reporte de campo); field = 1"

step "6. Colas de RabbitMQ"
docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q list_queues name messages messages_unacknowledged consumers

step "7. BD operativa"
DB=$("${C[@]}" ps -q operational-db)
docker exec "$DB" psql -U smartgrid -d smartgrid -c "select 'telemetry' t, count(*) from telemetry union all select 'grid_state', count(*) from grid_state union all select 'alerts', count(*) from alerts union all select 'field_reports', count(*) from field_reports union all select 'processed_messages', count(*) from processed_messages union all select 'state_outbox', count(*) from state_outbox"
docker exec "$DB" psql -U smartgrid -d smartgrid -c "select transformer_id, category, priority, status from alerts order by transformer_id"
docker exec "$DB" psql -U smartgrid -d smartgrid -c "select report_id, technician, transformer_id, event_type, priority, status from field_reports"

step "8. Idempotencia: el mismo X-Message-Id dos veces"
ts=$(date -u +"%Y-%m-%d %H:%M:%S"); id="idem-$(rnd | cut -c1-12)"
for k in 1 2; do echo "envío $k: HTTP $(curl -s -o /dev/null -w '%{http_code}' -H "X-Message-Id: $id" -H 'Content-Type: text/csv' --data "SM-0001,T-101,$ts,120.0,1.000,10.00,NORMAL" "$GW/telemetry")"; done
sleep 4; echo "processed_messages con ese id: $(docker exec "$DB" psql -U smartgrid -d smartgrid -Atc "select count(*) from processed_messages where id='$id'")"
echo "mismo id con otro contenido: HTTP $(curl -s -o /dev/null -w '%{http_code}' -H "X-Message-Id: $id" -H 'Content-Type: text/csv' --data "SM-0001,T-101,$ts,99.0,1.000,10.00,VOLTAGE_SAG" "$GW/telemetry")"
sleep 4; docker exec -u rabbitmq ami-r7-rabbitmq rabbitmqctl -q list_queues name messages | grep -E "DeadLetter"

step "9. Datagrama inválido"
echo "campos de menos: HTTP $(curl -s -o /dev/null -w '%{http_code}' -H 'X-Message-Id: bad-1' -H 'Content-Type: text/csv' --data 'SM-0001,T-101' "$GW/telemetry")"
echo "sin X-Message-Id: HTTP $(curl -s -o /dev/null -w '%{http_code}' -H 'Content-Type: text/csv' --data "SM-0001,T-101,$ts,120.0,1.000,10.00,NORMAL" "$GW/telemetry")"

step "10. Journal: gateway caído → pendientes → reenvío al volver"
"${C[@]}" stop gateway 2>&1 | tail -1
java -jar "$DIST_OP"/sm-sim.jar "$GW/telemetry" 1 10 "$J/sm2/pending.journal" > "$J.sm2a.log" 2>&1
echo "con el gateway caído: $(grep confirmed= "$J.sm2a.log" | tail -1); líneas en el journal: $(wc -l < "$J/sm2/pending.journal")"
"${C[@]}" start gateway 2>&1 | tail -1
for i in $(seq 1 30); do curl -fs "$GW/health" >/dev/null && break; sleep 1; done
java -jar "$DIST_OP"/sm-sim.jar "$GW/telemetry" 1 10 "$J/sm2/pending.journal" > "$J.sm2b.log" 2>&1
echo "al volver (reenvía los pendientes y envía una ronda nueva): $(grep confirmed= "$J.sm2b.log" | head -1) … $(grep confirmed= "$J.sm2b.log" | tail -1)"
sleep 8; echo "/metrics: $(curl -s "$PS/metrics")   (esperado telemetry = 1440 + 1 + 640 + 640 = 2721)"

step "11. Logs (últimas 25 líneas de cada servicio)"
for s in gateway telemetry-worker critical-event-worker field-report-worker operational-persistence; do echo "-- $s"; "${C[@]}" logs --no-color --tail 25 "$s" 2>&1 | sed 's/^/   /'; done

step "12. Errores en los logs"
"${C[@]}" logs --no-color "${OPS[@]}" 2>&1 | grep -i -E "exception|error|refused|failed" | sort | uniq -c | sort -rn | head -15 || true
echo "carga: $(uptime)"
