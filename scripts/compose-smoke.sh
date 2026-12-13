#!/usr/bin/env bash
# Repeatable offline smoke for the Docker Compose stack (STORY-INFRA-008). Starts docker/compose.yaml under its
# own unique project (gw2-cstack-<id>) on an ephemeral loopback frontend port, checks the three
# services, static UI, proxied global read, keyless refusal, same-origin session boundary, that only
# the frontend publishes a port, then restarts the stack (volumes kept) and verifies the managed
# schema is reused. Needs Docker with Compose v2, Bash, curl, GNU date; no GW2 key or ArenaNet access.
# Only this project's containers, network, volumes and images are removed on exit (compose down -v -p
# <project> and its two built images); other projects are never touched.
set -euo pipefail
cd "$(dirname "$0")/.."

ID="${GW2_SMOKE_ID:-$(date +%s)-$$}"
[[ "$ID" =~ ^[a-z0-9]+(-[a-z0-9]+)*$ && ${#ID} -le 40 ]] || {
  echo 'GW2_SMOKE_ID must be at most 40 lowercase letters/digits/hyphens' >&2; exit 1;
}
PROJECT="gw2-cstack-$ID"
TIMEOUT="${GW2_SMOKE_TIMEOUT_SECONDS:-300}"
# Explicit settings: ephemeral frontend port, loopback, throwaway password, no inherited .env values.
export GW2_STACK_HTTP_PORT='' GW2_STACK_HTTP_BIND=127.0.0.1 GW2_STACK_DB_PASSWORD="smoke-$RANDOM$RANDOM"
unset DATABASE_URL DATABASE_USER DATABASE_PASSWORD GW2_API_KEY
dc() { docker compose -p "$PROJECT" -f docker/compose.yaml -f "$WORK/smoke.yaml" "$@"; }

if [ -n "$(docker ps -aq --filter "label=com.docker.compose.project=$PROJECT")" ]; then
  echo "Project $PROJECT already exists; choose another GW2_SMOKE_ID" >&2; exit 1
fi
for kind in network volume; do
  if [ -n "$(docker "$kind" ls -q --filter "label=com.docker.compose.project=$PROJECT")" ]; then
    echo "Project $PROJECT has existing $kind resources; choose another GW2_SMOKE_ID" >&2; exit 1
  fi
done
if docker network inspect "${PROJECT}_default" >/dev/null 2>&1; then
  echo "Network ${PROJECT}_default already exists" >&2; exit 1
fi
for volume in "${PROJECT}_gw2-postgres" "${PROJECT}_gw2-icons"; do
  if docker volume inspect "$volume" >/dev/null 2>&1; then
    echo "Volume $volume already exists" >&2; exit 1
  fi
done
for image in "$PROJECT-backend" "$PROJECT-frontend"; do
  if docker image inspect "$image" >/dev/null 2>&1; then
    echo "Image $image already exists" >&2; exit 1
  fi
done

TEMP_ROOT=$(cd "${TMPDIR:-/tmp}" && pwd -P)
WORK=$(mktemp -d "$TEMP_ROOT/gw2-cstack.XXXXXXXX")
WORK=$(cd "$WORK" && pwd -P)
[[ "$WORK" == "$TEMP_ROOT"/gw2-cstack.* ]] || { echo 'Unexpected temporary path' >&2; exit 1; }

HOLDER=''
cleanup() {
  [ -z "$HOLDER" ] || docker rm -f "$HOLDER" >/dev/null 2>&1 || true
  dc down -v --remove-orphans >/dev/null 2>&1 || true
  # Compose names built images <project>-<service>; the shared postgres image is never removed.
  docker rmi "$PROJECT-backend" "$PROJECT-frontend" >/dev/null 2>&1 || true
  rm -rf "$WORK"
}
trap cleanup EXIT

# The production stack keeps its normal scheduler. Only this disposable smoke defers upstream work.
cat > "$WORK/smoke.yaml" <<'OVERRIDE'
services:
  backend:
    environment:
      GW2_GLOBAL_REFRESH_INITIAL_DELAY_MS: "86400000"
OVERRIDE

now_ms() { date +%s%3N; }
curl() { command curl --connect-timeout 2 --max-time 5 "$@"; }
fail() { echo "FAIL: $*" >&2; dc logs --tail 30 >&2 || true; exit 1; }
# Search a command's output without piping it into `grep -q`: under pipefail, grep exiting early on a
# match can kill the producer with SIGPIPE (141) and turn a present line into a failed pipeline.
logs_have() { local pattern=$1; shift; local text; text=$("$@" 2>&1) || true; grep -q -- "$pattern" <<<"$text"; }
expect() { echo "$1 -> $2"; [ "$2" = "$3" ] || fail "$1: expected $3, got $2"; }

start_stack() {
  local t0; t0=$(now_ms)
  dc up -d --build --wait --wait-timeout "$TIMEOUT" >/dev/null || fail "stack did not become healthy"
  echo "up_to_healthy_ms=$(( $(now_ms) - t0 ))"
  PORT=$(dc port frontend 8080 | head -1 | sed 's/.*://')
  BASE="http://127.0.0.1:$PORT"
}

check_stack() {
  services=$(dc config --services | sort | tr '\n' ' ')
  expect "services" "$services" "backend frontend postgres "
  running=$(dc ps --status running --services | sort | tr '\n' ' ')
  expect "running services" "$running" "backend frontend postgres "
  published=$(dc ps --format '{{.Service}}={{.Publishers}}' | tr '\n' ' ')
  echo "publishers: $published"
  for s in backend postgres; do
    [ -z "$(docker port "$(dc ps -q "$s")")" ] || fail "$s must publish no host port"
  done
  expect "frontend published on loopback" "$(dc port frontend 8080 | sed 's/:[0-9]*$//')" 127.0.0.1
  expect "GET / redirects permanently" "$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' "$BASE/" | sed "s|$BASE||")" "308 /home"
  expect "GET /index.html" "$(curl -s -o "$WORK/index.html" -w '%{http_code}' "$BASE/index.html")" 200
  grep -q '<div id="app"' "$WORK/index.html" || fail "index.html is not the application shell"
  expect "GET /home" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/home")" 200
  # Capture first: `grep -q` stops reading early, which kills the writer with SIGPIPE under pipefail.
  home_headers=$(curl -s -D - -o /dev/null "$BASE/home" | tr -d '\r')
  grep -qi '^X-Robots-Tag: index, follow' <<<"$home_headers" || fail "/home is not indexable"
  curl -s "$BASE/home" > "$WORK/home.html"
  for text in "How it all started" "Pick your problem" "TP sell, 13 Dec 2026. Just from Laurels." "GW2 beginner tips"; do
    grep -q "$text" "$WORK/home.html" || fail "/home document lacks prerendered text: $text"
  done
  ! grep -q 'style=' "$WORK/home.html" || fail "/home document carries a style attribute"
  for path in /welcome /welcome.html; do
    expect "$path redirects to /home" "$(curl -s -o /dev/null -w '%{http_code} %{redirect_url}' "$BASE$path" | sed "s|$BASE||")" "308 /home"
  done
  curl -s "$BASE/robots.txt" > "$WORK/robots.txt"
  for line in 'Allow: /$' 'Allow: /home$' 'Allow: /assets/' 'Allow: /og-home.png$' 'Allow: /sitemap.xml$' 'Disallow: /' 'Sitemap: https://gw2-crafting.de/sitemap.xml'; do
    grep -qxF -- "$line" "$WORK/robots.txt" || fail "robots.txt lacks $line"
  done
  curl -s -D "$WORK/sitemap.h" -o "$WORK/sitemap.xml" "$BASE/sitemap.xml"
  head -1 "$WORK/sitemap.h" | grep -q ' 200' || fail "/sitemap.xml is not served"
  grep -qi '^Content-Type: application/xml' "$WORK/sitemap.h" || fail "/sitemap.xml is not application/xml"
  [ "$(grep -o '<loc>[^<]*</loc>' "$WORK/sitemap.xml")" = '<loc>https://gw2-crafting.de/home</loc>' ] || fail "sitemap must list exactly /home"
  expect "GET /sitemap-x.xml stays blocked" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/sitemap-x.xml")" 404
  curl -s -D "$WORK/og.h" -o /dev/null "$BASE/og-home.png"
  head -1 "$WORK/og.h" | grep -q ' 200' || fail "/og-home.png is not served"
  grep -qi '^Content-Type: image/png' "$WORK/og.h" || fail "/og-home.png is not image/png"
  expect "GET /crafting direct URL" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/crafting")" 200
  expect "proxied global read /api/system/status" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/system/status")" 200
  expect "keyless account read /api/account/bank" "$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/account/bank")" 401
  expect "session proof, matching Origin, no key" "$(curl -s -o /dev/null -w '%{http_code}' -X POST -H "Origin: $BASE" "$BASE/api/session")" 400
  expect "session proof, foreign Origin" "$(curl -s -o /dev/null -w '%{http_code}' -X POST -H 'Origin: http://evil.example' "$BASE/api/session")" 403
  expect "session proof, no Origin" "$(curl -s -o /dev/null -w '%{http_code}' -X POST "$BASE/api/session")" 403
  expect "backend uid (non-root)" "$(dc exec -T backend id -u)" 10001
  expect "icon volume writable" "$(dc exec -T backend sh -c 'touch /app/data/icons/.w && rm /app/data/icons/.w && echo ok')" ok
}

# Web-server hardening (STORY-WEB-475): security headers on every location, request size limits, and
# a quiet access log for the container health check.
check_web_server() {
  local path headers
  # One path per location block of default.conf.template (the /api/ nested feedback block inherits it).
  for path in / /home /welcome /welcome.html /api/system/status /assets/missing.js /robots.txt /sitemap.xml /og-home.png /index.html /crafting; do
    headers=$(curl -s -D - -o /dev/null "$BASE$path" | tr -d '\r')
    for header in 'Content-Security-Policy: default-src' 'X-Content-Type-Options: nosniff' \
        'Referrer-Policy: strict-origin-when-cross-origin' 'X-Frame-Options: DENY' 'X-Robots-Tag:'; do
      grep -qi -- "^$header" <<<"$headers" || fail "$path lacks header $header"
    done
    [ "$(grep -ci '^X-Content-Type-Options:' <<<"$headers")" = 1 ] || fail "$path sends nosniff more than once"
  done
  for path in /index.html /crafting /robots.txt /home; do
    cache_headers=$(curl -s -D - -o /dev/null "$BASE$path")
    grep -qi '^Cache-Control: no-cache' <<<"$cache_headers" || fail "$path lost Cache-Control"
  done
  head -c 2097152 /dev/zero > "$WORK/body2m"
  head -c 5242880 /dev/zero > "$WORK/body5m"
  expect "2 MB body to /api/ is refused" "$(command curl --max-time 20 -s -o /dev/null -w '%{http_code}' -X POST --data-binary @"$WORK/body2m" "$BASE/api/system/status")" 413
  for path in /api/account/feedback/tickets/1/messages/2/images /api/system/feedback/tickets/1/messages/2/images; do
    code=$(command curl --max-time 20 -s -o /dev/null -w '%{http_code}' -X POST --data-binary @"$WORK/body5m" "$BASE$path")
    echo "5 MB body to $path -> $code"
    [ "$code" != 413 ] || fail "$path refused a 5 MB body at the proxy"
  done
  expect "2 MB body to the feedback text endpoint is refused" "$(command curl --max-time 20 -s -o /dev/null -w '%{http_code}' -X POST --data-binary @"$WORK/body2m" "$BASE/api/account/feedback/tickets")" 413
  # Health check: loopback /api/system/status is not logged; the same path from the host gateway is.
  docker exec "$(dc ps -q frontend)" wget -q -O /dev/null http://127.0.0.1:8080/api/system/status
  curl -s -o /dev/null "$BASE/api/system/status?from=host"
  curl -s -o /dev/null "$BASE/crafting"
  sleep 1
  local log; log=$(dc logs --no-log-prefix frontend 2>&1)
  # Loopback health checks log "GET /api/system/status 200 <bytes>", as do host requests; compare counts
  # against the host requests made by this script.
  docker exec "$(dc ps -q frontend)" wget -q -O /dev/null http://127.0.0.1:8080/api/system/status
  sleep 1
  local after; after=$(dc logs --no-log-prefix frontend 2>&1)
  [ "$(grep -c '/api/system/status' <<<"$after")" = "$(grep -c '/api/system/status' <<<"$log")" ] \
    || fail "a loopback /api/system/status request was logged"
  grep -q 'GET /api/system/status 200' <<<"$log" || fail "the same path from another address was not logged"
  grep -q 'GET /crafting 200' <<<"$log" || fail "a request from another address was not logged"
}

echo "== first startup ($PROJECT)"
start_stack
check_stack
check_web_server
dc logs backend 2>&1 | grep '\[schema\]' || true
logs_have 'versioned chain applied (found EMPTY)' dc logs backend || fail "first start did not initialize an empty schema"
for s in postgres backend frontend; do
  echo "image_bytes $s=$(docker inspect -f '{{.Size}}' "$(dc images -q "$s" | head -1)" 2>/dev/null || echo n/a)"
done

if [ -d frontend/node_modules/playwright-core ]; then
  echo "== browser smoke (navigation and connection UI)"
  GW2_FRONTEND_URL="$BASE" node frontend/scripts/stack-browser-smoke.mjs || fail "browser smoke failed"
else
  echo "browser smoke SKIPPED (run npm ci in frontend/ to include it)"
fi

wait_proxy() {
  local deadline code
  deadline=$(( $(now_ms) + TIMEOUT * 1000 ))
  while [ "$(now_ms)" -lt "$deadline" ]; do
    code=$(curl -s -o /dev/null -w '%{http_code}' "$BASE/api/system/status" || true)
    [ "$code" = 200 ] && return
    sleep 0.2
  done
  fail "proxy did not recover after backend address change"
}

echo "== backend address change and backend-only recreation without frontend restart"
old_backend=$(dc ps -q backend)
old_frontend=$(dc ps -q frontend)
old_frontend_started=$(docker inspect -f '{{.State.StartedAt}}' "$old_frontend")
# Occupy the released address with a temporary owned container. Automatic allocation works on
# engines that reject --ip on default-IPAM networks. The backend process and data stay unchanged.
old_ip=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$old_backend")
docker network disconnect "${PROJECT}_default" "$old_backend"
HOLDER=$(docker run -d --network "${PROJECT}_default" --entrypoint sh "$PROJECT-frontend" -c 'sleep 300')
docker network connect --alias backend "${PROJECT}_default" "$old_backend"
moved_ip=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$old_backend")
[ "$moved_ip" != "$old_ip" ] || fail "backend reconnect did not change its IP"
wait_proxy
docker rm -f "$HOLDER" >/dev/null
HOLDER=''
dc up -d --no-deps --force-recreate --wait --wait-timeout "$TIMEOUT" backend >/dev/null || fail "backend recreation failed"
[ "$(dc ps -q backend)" != "$old_backend" ] || fail "backend was not recreated"
new_ip=$(docker inspect -f '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' "$(dc ps -q backend)")
[ "$new_ip" != "$moved_ip" ] || fail "backend recreation did not change its IP"
wait_proxy
[ "$(dc ps -q frontend)" = "$old_frontend" ] || fail "frontend was unexpectedly replaced"
[ "$(docker inspect -f '{{.State.StartedAt}}' "$old_frontend")" = "$old_frontend_started" ] || fail "frontend was unexpectedly restarted"
check_stack
echo "backend address $old_ip -> $moved_ip -> $new_ip; untouched frontend recovered via DNS"

echo "== restart (containers recreated, volumes kept)"
dc down >/dev/null
start_stack
check_stack
dc logs backend 2>&1 | grep '\[schema\]' || true
logs_have 'unmanaged schema reset' dc logs backend && fail "restart reset the schema"
logs_have 'versioned chain applied (found MANAGED)' dc logs backend || fail "restart did not find a managed schema"
echo "PASS"
