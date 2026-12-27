# Changelog

All notable changes to **BaseNexus** are documented in this file.
Target platform: **Minecraft `1.21.1` / NeoForge `21.1.77` / Java `21` / GeckoLib `4.9.6`**.

---

## [1.0.0-alpha.1] — 2026-12-27

First public alpha release candidate (consolidating V12 polish and V13 release metadata).

### Release Prep (V13)
- Bumped `mod_version` to `1.0.0-alpha.1` in `gradle.properties`.
- Set `mod_authors` to `Kaito-Seirin`.
- Added MIT `LICENSE` (`Copyright (c) 2026 Kaito-Seirin`).
- Added ready-to-paste Modrinth page draft in `docs/MODRINTH_PAGE.md` (EN + RU summary, compat table, Known Issues, Content Disclosures).
- Updated `PROJECT_STATUS.md` and created this `CHANGELOG.md`.

### Gameplay, Systems & Fixes (V12 & Packet 4b)
- **Self-Destruct Meltdown Persistence (`OPEN-02`):** `SelfDestructSequence` now serializes and restores active crater meltdown progress and cable-melting BFS queues (`SdMeltdown`, `SdCraterStep`, `SdCraterMaxR`, `SdCablesMelted`, `SdMeltQueue`, `SdMeltVisited`) across server restarts.
- **Localization & i18n (`OPEN-03`):**
  - Replaced hardcoded `[САБОТАЖ]` alert in `GridSabotageHandler` with `message.basenexus.sabotage.pole_damaged`.
  - Achieved full `en_us.json` / `ru_ru.json` key parity (`348` keys each, `0` missing entries).
- **Advancement Tree (`11` Advancements):** Added server-side `NexusAdvancements` helper and 11 progression advancements (`root`, `tier_1_online`, `cooling_online`, `drone_hangar`, `outpost_network`, `kinetic_mk2`, `relic_finder`, `firewall_breach`, `proto_liquidated`, `ark_evac`, `citadel_t5`).
- **Config-Gated Relic Recipes:** Registered custom NeoForge recipe condition `basenexus:config_flag` (`ConfigFlagCondition`) and added crafting recipes for `relic_solar_array`, `relic_rtg_core`, and `quantum_core_tap` gated behind `allowCraftRelicGenerators` (plus `kinetic_expander_card` recipe).
- **Create Kinetic Input MK2 & Multiblock Upgrades:**
  - Added `KineticInputUpgraderItem` (`kinetic_expander_card`) to upgrade Create Kinetic Input T0 (`1×1×1`) into the MK2 multiblock (`3×2×1`) with new `kinetic_input_mk2` geometry, animations, and textures.
  - Added `IEnergyPortMaster` for safe FE capability exposure through multiblock dummy ports.
  - Added `MultiblockRelocator` to safely relocate/clear upgrade footprints without destroying BaseNexus, Create, or BlockEntity-backed blocks.
  - Added `UpgradeScaffoldRenderer`, `CoreBeamRenderHelper`, and upgrade-state crystal dimming on `BaseCoreRenderer`.
- **Cold Sweat & TaCZ Integration Polish:**
  - Added dome airlock tracking (`ColdSweatCompat.trackDomeAirlock`) with debouncing and player state cleanup on login/logout in `BaseProtectionEvents`.
  - Wired `InfectedCoreEvents.shouldBlockGunDamage` and `shouldBlockAmmoHit` into the TaCZ reflection hooks so the Infected Core crimson shield properly blocks modded gunfire.
- **Infected Core Tiered Models:** Added tiered GeoLib models and animations for `infected_core_t0` through `infected_core_t5`.
- **Audio Spec:** Added `docs/AUDIO_SPEC.md` documenting technical specs (Mono 44.1 kHz OGG Vorbis, target duration & LUFS) for replacing the 6 short placeholder SFX files externally.
- **Verification:** `tools/check_server_safety.py` passes with `0` violations (`212` Java files total; `138` common/server checked, `73` client package, `1` client mixin).

### Post-v11 Hotfix
- Fixed block/entity renderer rotations and crystal vertical offset handling.
- Hardened concurrent collection access to prevent `ConcurrentModificationException` (e.g. `ConcurrentHashMap`-backed trackers in ATS controllers and airlock state maps).
- Fixed 3D held-item / block-item rendering issues (including `noOcclusion()` on custom 3D generator/pedestal blocks).

---

## Earlier Internal Milestones

### v11 (commit `9010328`)
- Centered 3D GeckoLib block models across base structures.
- Implemented physical FE cables and cable visuals.
- Overhauled the Infected Core (`InfectedCore`) encounter and visuals.

### v12-internal / v6.0.0 baseline (commits `45cf667`, `385505b`)
- Multi-stage Prototype Assembly Bench (`PrototypeAssemblyBench`), C.A.S.S.I.E. EN/RU FIFO intercom voice, admin `/basenexus test` and `/basenexus dump` commands, drone roles & quadcopter.
- Added optional `BaseNexusJadePlugin` (`Jade 15.11.0+neoforge`), Orpheus emergency pod, instant `DieselAtsController` blackout wake, `GridSabotageHandler` (`Spore` / `The Hordes`), 32-bit `ContainerData` for `ShieldGateMenu`, offline Three.js preview workbench (`tools/preview/`).

### v10 – v10.5 (commits `11ed669` – `c87277a`)
- Full-mod creative, gameplay, and asset overhaul passes across core defense systems, drones, power grid, and UI screens.
