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
                      sps/master (personal base + build tweaks)
                        │
                        ▼  feature branch / merge updates
                      sps/pebble (expanded Pebble telemetry & commands)
```

## Active Branches

| Local Branch | Tracks | Provenance & Purpose |
| :--- | :--- | :--- |
| **`master`** | `upstream/master` | Clean mirror of official `nightscout/AndroidAPS` `master`. Never committed to directly; fast-forwarded from `upstream/master` and merged into `sps/master` when upgrading AAPS releases. |
| **`sps/master`** | `origin/sps/master` | Personal base branch on top of `master`. Carries personal baseline patches (automation range/filtering `caf1fedbd9`, Gradle memory + master commit-check bypass `17a3319546`) and merges upstream releases from `master`. |
| **`sps/pebble`** | `origin/sps/pebble` | Primary development branch built on top of `sps/master`. Contains the expanded `plugins:pebble` telemetry & bi-directional command system and its documentation in `sps/`. |

## Updating to a New Upstream AAPS Release

```bash
# 1. Fast-forward local master from official upstream
git checkout master
git pull --ff-only upstream master

# 2. Merge into sps/master and push
git checkout sps/master
git merge master
git push origin sps/master

# 3. Merge into sps/pebble, verify tests, and push
git checkout sps/pebble
git merge sps/master
./gradlew :plugins:pebble:testFullDebugUnitTest
git push origin sps/pebble
```
