#!/usr/bin/env bash
# Server-Side Automatic Wireless ADB Discovery & Proxy over WireGuard (wg-easy)
#
# Zero-Termux, zero-SSH-tunnel solution:
# 1. Checks if an Android device is already online in `adb devices`.
# 2. Otherwise, inspects the `wg-easy` Docker container to find the active WireGuard peer
#    (default 10.8.0.2) and scans ports 30000-49999 from inside `wg-easy` to find the
#    phone's active Android Wireless Debugging TLS port.
# 3. Starts a clean TCP forwarder inside `wg-easy` (<wg-easy-ip>:15555 -> 10.8.0.2:<port>)
#    and connects the server's ADB daemon to it.
#
# Also supports `sps/scripts/wg-adb-connect.sh pair <6-digit-code>` to auto-discover the
# pairing port over WireGuard without typing IP or port numbers!

set -euo pipefail

ADB_BIN="${ADB_BIN:-$(command -v adb 2>/dev/null || echo "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$HOME/android-sdk}}/platform-tools/adb")}"
WG_CONTAINER="${WG_CONTAINER:-wg-easy}"
WG_PEER_IP="${WG_PEER_IP:-10.8.0.2}"
PROXY_PORT="${WG_PROXY_PORT:-15555}"
SCAN_TIMEOUT_MS="${SCAN_TIMEOUT_MS:-250}"

# Disconnect any stale offline localhost/proxy endpoints first
for stale in $("$ADB_BIN" devices | awk '$2 == "offline" {print $1}'); do
    "$ADB_BIN" disconnect "$stale" >/dev/null 2>&1 || true
done

cmd="${1:-connect}"
explicit_port="${ADB_PORT:-}"
pair_code=""

# Allow flexible invocations:
#   wg-adb-connect.sh 39123
#   wg-adb-connect.sh connect [39123]
#   wg-adb-connect.sh pair <code> [39123]
if [[ "$cmd" =~ ^[0-9]{4,5}$ ]]; then
    explicit_port="$cmd"
    cmd="connect"
elif [[ "$cmd" == "connect" ]]; then
    if [[ -n "${2:-}" ]] && [[ "${2:-}" =~ ^[0-9]{4,5}$ ]]; then
        explicit_port="$2"
    fi
elif [[ "$cmd" == "pair" ]]; then
    pair_code="${2:-}"
    if [[ -n "${3:-}" ]] && [[ "${3:-}" =~ ^[0-9]{4,5}$ ]]; then
        explicit_port="$3"
    fi
fi

if [[ "$cmd" == "connect" && -z "$explicit_port" ]]; then
    # If a real hardware device is already online and responsive, reuse it immediately
    existing=$("$ADB_BIN" devices | awk 'NR>1 && $2 == "device" && $1 !~ /^emulator-/ {print $1; exit}')
    if [[ -n "$existing" ]]; then
        if "$ADB_BIN" -s "$existing" shell true >/dev/null 2>&1; then
            echo "[+] ADB already connected to ${existing}"
            exit 0
        else
            "$ADB_BIN" disconnect "$existing" >/dev/null 2>&1 || true
        fi
    fi
fi

WG_CONTAINER_IP=$(docker inspect "$WG_CONTAINER" --format '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}' 2>/dev/null || true)
if [[ -z "$WG_CONTAINER_IP" ]]; then
    echo "[-] Could not find running Docker container '$WG_CONTAINER'." >&2
    exit 1
fi

if [[ -n "$explicit_port" ]]; then
    echo "[+] Using specified Wireless Debugging port: ${explicit_port}"
    OPEN_PORTS="$explicit_port"
else
    if ! docker exec "$WG_CONTAINER" ping -c 1 -W 2 "$WG_PEER_IP" >/dev/null 2>&1; then
        echo "[-] Peer ${WG_PEER_IP} is unreachable over WireGuard (${WG_CONTAINER})." >&2
        echo "    Wake your phone and ensure the WireGuard tunnel is active, then retry." >&2
        exit 1
    fi

    echo "[*] Scanning ${WG_PEER_IP} (via ${WG_CONTAINER} @ ${WG_CONTAINER_IP}) for open Wireless Debugging port (timeout: ${SCAN_TIMEOUT_MS}ms)..."

    OPEN_PORTS=$(docker exec "$WG_CONTAINER" node -e '
const net = require("net");
const host = process.argv[1];
const timeoutMs = parseInt(process.argv[2] || "250", 10);
const ports = [];
for (let p = 30000; p <= 49999; p++) ports.push(p);
let idx = 0, active = 0;
const found = [];
function next() {
  while (active < 500 && idx < ports.length) {
    const port = ports[idx++];
    active++;
    const s = new net.Socket();
    s.setTimeout(timeoutMs);
    s.on("connect", () => { found.push(port); s.destroy(); });
    s.on("timeout", () => s.destroy());
    s.on("error", () => {});
    s.on("close", () => {
      active--;
      if (idx < ports.length) next();
      else if (active === 0) console.log(found.join(" "));
    });
    s.connect(port, host);
  }
}
next();
' "$WG_PEER_IP" "$SCAN_TIMEOUT_MS")

    if [[ -z "$OPEN_PORTS" ]]; then
        echo "[-] No open Wireless Debugging ports (30000-49999) found on ${WG_PEER_IP}." >&2
        echo "    Make sure:" >&2
        echo "      1. WireGuard is connected on your phone" >&2
        echo "      2. Wireless debugging is toggled ON (needs Wi-Fi or Hotspot active)" >&2
        echo "    Tip for high-latency connections (e.g. airplane Wi-Fi):" >&2
        echo "      Check 'IP address & Port' in Wireless Debugging settings and provide port directly:" >&2
        echo "      ./sps/scripts/install-release.sh <port>" >&2
        exit 1
    fi
fi

echo "[+] Found open port(s) on ${WG_PEER_IP}: ${OPEN_PORTS}"

start_wg_proxy() {
    local target_port="$1"
    local proxy_port="$2"
    # Kill any previous node proxy inside wg-easy listening on proxy_port
    docker exec "$WG_CONTAINER" sh -c "pkill -f 'listen\\(${proxy_port}' 2>/dev/null || true"
    docker exec -d "$WG_CONTAINER" node -e "
const net = require('net');
net.createServer((client) => {
  const target = net.connect(${target_port}, '${WG_PEER_IP}');
  client.pipe(target);
  target.pipe(client);
  client.on('error', () => target.destroy());
  target.on('error', () => client.destroy());
}).listen(${proxy_port}, '0.0.0.0');
"
    sleep 0.5
}

if [[ "$cmd" == "pair" ]]; then
    if [[ -z "$pair_code" ]]; then
        echo "Usage: $0 pair <6-digit-pairing-code> [port]" >&2
        exit 1
    fi
    PAIR_PROXY_PORT=$((PROXY_PORT + 1))
    for port in $OPEN_PORTS; do
        echo "[*] Trying pairing against ${WG_PEER_IP}:${port}..."
        start_wg_proxy "$port" "$PAIR_PROXY_PORT"
        if "$ADB_BIN" pair "${WG_CONTAINER_IP}:${PAIR_PROXY_PORT}" "$pair_code"; then
            echo "[+] Paired successfully!"
            docker exec "$WG_CONTAINER" sh -c "pkill -f 'listen\\(${PAIR_PROXY_PORT}' 2>/dev/null || true"
            exit 0
        fi
    done
    echo "[-] Pairing failed on all open ports (${OPEN_PORTS})." >&2
    exit 1
fi

for port in $OPEN_PORTS; do
    echo "[*] Proxying ${WG_CONTAINER_IP}:${PROXY_PORT} -> ${WG_PEER_IP}:${port}..."
    start_wg_proxy "$port" "$PROXY_PORT"
    "$ADB_BIN" disconnect "${WG_CONTAINER_IP}:${PROXY_PORT}" >/dev/null 2>&1 || true
    "$ADB_BIN" connect "${WG_CONTAINER_IP}:${PROXY_PORT}" >/dev/null 2>&1 || true
    echo "[*] Waiting for ADB session to become ready..."
    for _ in {1..8}; do
        sleep 1.5
        if "$ADB_BIN" -s "${WG_CONTAINER_IP}:${PROXY_PORT}" shell true >/dev/null 2>&1; then
            echo "[+] Connected over WireGuard! Device status:"
            "$ADB_BIN" devices -l
            exit 0
        fi
    done
done

echo "[-] Could not establish an authenticated ADB session on port(s): ${OPEN_PORTS}" >&2
exit 1
