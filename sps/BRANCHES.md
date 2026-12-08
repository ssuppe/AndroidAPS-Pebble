# Branch Provenance & Sync Workflow

## Remotes

| Remote | URL | Role |
| :--- | :--- | :--- |
| **`upstream`** | `https://github.com/nightscout/AndroidAPS` | Official upstream AndroidAPS repository |
| **`origin`** | `git@github.com:ssuppe/AndroidAPS-Pebble.git` | Personal GitHub fork (`sps/*` branches) |
| **`ruud`** | `https://github.com/ruudvandenbrink/AndroidAPS.git` | Third-party reference fork |

## Branch Lineage

```text
upstream/master  ──▶  master (clean mirror)
                        │
                        ▼  merge upstream releases
                      sps/pebble (clean public Pebble-only fork)
                        │
                        ▼  merge Pebble + personal tweaks
                      sps/master (personal device build: Pebble + personal patches)
```

## Active Branches

| Local Branch | Tracks | Provenance & Purpose |
| :--- | :--- | :--- |
| **`master`** | `upstream/master` | Clean mirror of official `nightscout/AndroidAPS` `master`. Never committed to directly; fast-forwarded from `upstream/master` when upgrading AAPS releases. |
| **`sps/pebble`** | `origin/sps/pebble` | Clean public fork on top of `master`. Contains **only** the expanded `plugins:pebble` telemetry & bi-directional command system and its docs in `sps/` — no personal tweaks. |
| **`sps/master`** | `origin/sps/master` | Personal build branch combining `sps/pebble` + personal patches (`InputPercent` 30–300%, forced `SourceSensor.advancedFilteringSupported() = true`, `app/build.gradle.kts` `gitAllCommitted` bypass, `gradle.properties` memory tuning, and `sps/scripts/` wireless ADB install helpers). |

## Updating to a New Upstream AAPS Release

```bash
# 1. Fast-forward local master from official upstream
git checkout master
git pull --ff-only upstream master

# 2. Merge into sps/pebble, commit (required for gitAllCommitted check), and verify tests/build
git checkout sps/pebble
git merge master
./gradlew :plugins:pebble:testDebugUnitTest :app:compileFullDebugKotlin

# 3. Stop Gradle daemon before switching branches (gradle.properties JVM args differ)
./gradlew --stop

# 4. Merge sps/pebble into sps/master for personal device builds
git checkout sps/master
git merge sps/pebble
./gradlew --no-daemon --no-parallel --max-workers=1 \
  -Dorg.gradle.jvmargs="-Xmx2g -XX:MaxMetaspaceSize=512m -XX:+UseParallelGC -Xss4m" \
  -Pkotlin.daemon.jvm.options="-Xmx2g" \
  :plugins:pebble:testDebugUnitTest :app:compileFullDebugKotlin
```

## Installing a Release Build via Wireless ADB (`sps/master`)

After building a signed `:app:assembleFullRelease` APK (`app/build/outputs/apk/full/release/app-full-release.apk`):

```bash
# Auto-reuse existing wireless ADB or discover Pixel port over WireGuard (wg-easy) and install in-place
./sps/scripts/install-release.sh

# Or pass an explicit Wireless Debugging port (e.g., on high-latency Wi-Fi)
./sps/scripts/install-release.sh <port>

# One-time pairing over WireGuard if needed
./sps/scripts/wg-adb-connect.sh pair <6-digit-code> [port]
```
