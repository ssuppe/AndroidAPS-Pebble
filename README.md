# AndroidAPS (Pebble Edition Fork)

This repository is a fork of [AndroidAPS](https://github.com/nightscout/AndroidAPS) (based on **v4.0.1**) designed to provide extended telemetry and bi-directional command support for Pebble smartwatches, including the companion [PebbleAAPS](https://github.com/ssuppe/PebbleAAPS) watchface.

### Purpose & High-Level Design
* **Pebble Plugin Expansion**: Expands the `plugins:pebble` module to pack and transmit rich status dictionary payloads and process incoming watch commands via **PebbleKit Android 2** (`io.rebble.pebblekit2` `AppMessage`). Watchapps communicating with this fork should declare `info.nightscout.androidaps` in `companionApp` and must not bundle PebbleKit JS (PKJS / Clay).
* **Enriched Telemetry**: Transmits blood glucose, trend arrows, IOB, COB, basal rates, deltas, target ranges, and 36-point historical BG graph data for watchface rendering.
* **Bi-Directional Watch Commands**: Accepts and processes commands sent from a companion Pebble Controller watch app:
  * **Bolus Wizard Calculation & Execution**: Calculates bolus suggestions with carb inputs, BG readings, dose percentage adjustments, and carb delay offsets, delivering treatment directly to the pump upon confirmation.
  * **Temp Targets**: Sets manual temp targets or quick presets (Eating Soon, Activity, Hypo, Cancel).
  * **Quick Controls**: Alarm snoozing/muting, emergency bolus stopping, and extended carbs (eCarbs) logging.
* **Twin-UUID Architecture & Preferences**: Uses independent UUID channels for telemetry broadcast (`pebble_app_uuid`) and command transactions (`pebble_controller_uuid`), plus a configurable Quick Bolus increment (`pebble_quick_bolus_increment`, `0.1–1.0 U`), all configurable in AAPS preferences.
* **Developer Protocol Spec**: Full C developer protocol and payload specification documented in [`sps/eng/commands/PEBBLE_APP_PROTOCOL_SPEC.md`](sps/eng/commands/PEBBLE_APP_PROTOCOL_SPEC.md).
* **Mirrored Design**: The data extraction, mapping, and command processing logic intentionally mirrors the existing `plugins:wear` (Wear OS) module design for safety and reliability.
* **Minimal Scope**: No changes have been made to core looping, safety checks, or pump driver logic outside of the Pebble companion plugin.

### AI Assistance & Testing
This fork was developed with AI assistance and personally tested.


### Disclaimer
All information and code described here—including this Pebble plugin and any watchfaces or code that communicates with it—is for informational and educational purposes only. Use Nightscout and AAPS at your own risk, and do not use the information or code to make medical decisions. Nightscout currently makes no attempt at HIPAA privacy compliance.

Use of code from github.com is without warranty or formal support of any kind. Please review this repository’s LICENSE for details.

All product and company names, trademarks, servicemarks, registered trademarks, and registered servicemarks are the property of their respective holders. Their use is for information purposes and does not imply any affiliation with or endorsement by them.

---

# AAPS
* Check the wiki: https://wiki.aaps.app
* Want to contribute? Please read [CONTRIBUTING.md](CONTRIBUTING.md) first — note that AI-generated pull requests are not welcome.
*  Everyone who’s been looping with AAPS needs to fill out the form after 3 days of looping  https://docs.google.com/forms/d/14KcMjlINPMJHVt28MDRupa4sz4DDIooI4SrW0P3HSN8/viewform?c=0&w=1

[![Support Server](https://img.shields.io/discord/629952586895851530.svg?label=Discord&logo=Discord&colorB=7289da&style=for-the-badge)](https://discord.gg/4fQUWHZ4Mw)

[![CircleCI](https://circleci.com/gh/nightscout/AndroidAPS/tree/master.svg?style=svg)](https://circleci.com/gh/nightscout/AndroidAPS/tree/master)
[![Crowdin](https://d322cqt584bo4o.cloudfront.net/androidaps/localized.svg)](https://translations.aaps.app/project/androidaps)
[![Documentation Status](https://readthedocs.org/projects/androidaps/badge/?version=latest)](https://wiki.aaps.app/en/latest/?badge=latest)
[![codecov](https://codecov.io/gh/nightscout/AndroidAPS/branch/master/graph/badge.svg?token=EmklfIV6bH)](https://codecov.io/gh/nightscout/AndroidAPS)

DEV: 
[![CircleCI](https://circleci.com/gh/nightscout/AndroidAPS/tree/dev.svg?style=svg)](https://circleci.com/gh/nightscout/AndroidAPS/tree/dev)
[![codecov](https://codecov.io/gh/nightscout/AndroidAPS/branch/dev/graph/badge.svg?token=EmklfIV6bH)](https://codecov.io/gh/nightscout/AndroidAPS/tree/dev)

<img src="https://cdn.iconscout.com/icon/free/png-256/bitcoin-384-920569.png" srcset="https://cdn.iconscout.com/icon/free/png-512/bitcoin-384-920569.png 2x" alt="Bitcoin Icon" width="100">

3KawK8aQe48478s6fxJ8Ms6VTWkwjgr9f2
