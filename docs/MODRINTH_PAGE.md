# Modrinth Publishing Draft — BaseNexus (`1.0.0-alpha.1`)

> Ready-to-paste copy and release checklist for Modrinth.

---

## Release Metadata & Checklist

- **Project Name:** `Base Nexus` (`basenexus`)
- **Version:** `1.0.0-alpha.1`
- **Release Channel:** `alpha`
- **Minecraft Version:** `1.21.1`
- **Mod Loader:** `NeoForge` (`21.1.77` / `[21.1.0,)`)
- **Required Dependency:** `GeckoLib` (`4.9.6` / `[4.7,5.0)`)
- **License:** `MIT`
- **Source / Issues:** `https://github.com/Kaito-Seirin/basenexus`
- **Categories:** `technology`, `game-mechanics`, `adventure`, `mobs`, `utility`
- **Environment:** Client & Server (both required)

### Pre-Publish Checklist
- [ ] Run `.\build.bat` and verify `build/libs/basenexus-1.0.0-alpha.1.jar` is produced cleanly.
- [ ] Smoke-test the JAR in NeoForge `1.21.1` (singleplayer + dedicated server) with `GeckoLib 4.9.6`.
- [ ] Click-verify all external dependency/compat URLs below before hitting Publish.
- [ ] Upload project icon (e.g. `400×400`+ PNG) and 3–6 in-game screenshots (Base Core T0–T5, Shield Gate, Kinetic Input MK2, Infected Core, Tactical Table/Radar).
- [ ] Mark release channel as **`alpha`** and keep `Known Issues` visible.
- [ ] Attach `CHANGELOG.md` highlights for `1.0.0-alpha.1` in the Modrinth version changelog field.

---

## Short Summary (EN — 149 / 160 chars)

```text
Sci-fi cooperative base defense for NeoForge 1.21.1: T0-T5 Base Core, forcefields, drones, power grids, Proto-Hivemind raids & rich mod integrations.
```

---

## Full Project Body (EN Markdown — Ready to Paste)

# Base Nexus

**Build a living sci-fi stronghold, wire a resilient power grid, deploy autonomous drones, and hold the line against fungal and horde apocalypses.**

**Base Nexus** is a cooperative base-defense, automation, and survival mod for **Minecraft 1.21.1 (NeoForge)** powered by **GeckoLib**. Designed for tech and apocalypse modpacks, it brings a central evolving multiblock **Base Core**, physical forcefield domes, backup diesel ATS power switching, autonomous utility drones, and an endgame **Infected Proto-Core** threat.

> **Alpha Notice (`1.0.0-alpha.1`):** This is the first public alpha release. Core systems are feature-rich and server-safety audited, but full modpack runtime testing and replacement of a few placeholder sound effects are still underway. Always back up existing worlds before updating.

---

## Key Features

- **Evolving Base Core (T0–T5):**
  - Multi-tier multiblock with Forge Energy (FE) buffer, upkeep, thermal management, and upgrade construction scaffolding (`UpgradeScaffoldRenderer`).
  - Safe upgrade footprint handling (`MultiblockRelocator`) that relocates obstructing blocks without breaking Base Nexus, Create, or BlockEntity-backed blocks.
  - Tactical modes (`Siege`, `Overdrive`, `Stealth`, `Mini-Dome`), mutually exclusive `CLIMATE` ↔ `CRYO` modules, the one-shot **Orpheus** emergency pod (≤ 12% HP on T1+), and **Phoenix** continuity protocol.
  - Two-step **Self-Destruct** meltdown with persistent crater and cable-melting state saved across server restarts, plus a non-interruptible FIFO **C.A.S.S.I.E.** intercom voice system (`EN` default / `RU` placeholder / `OFF`).
- **Power Grid, Backups & Sabotage:**
  - `LV` / `MV` / `HV` power poles, overhead and underground energy cables, energy collectors, capacitors, and relic generators (`Relic Solar Array`, `Relic RTG Core`, `Quantum Core Tap` — optionally craftable via `allowCraftRelicGenerators`).
  - **Diesel ATS Controller:** instantly wakes backup power during Base Core blackouts with selectable signal polarity (`NORMAL` / `INVERTED`).
  - **Grid Sabotage:** when *Spore* or *The Hordes* are installed, hostile mobs near power poles can trip lines or infect adjacent cables with mycelium.
- **Forcefields, Gates & Reconnaissance:**
  - **Shield Gates** (presets: `1×2`, `2×3`, `4×4`, `6×5`) with 32-bit synced shield HP and **Decontamination Chamber**.
  - **Sensor Radar** and **Holo Tactical Table** with team access checks and modded threat tracking.
  - **Autonomous Drones**, **Drone Hangar**, **Ark** evacuation beacon, and **Black Box** recovery mini-events with perimeter patrol spawns and rare loot.
- **Endgame Bio-Threat & Progression:**
  - **Infected Proto-Core** (tiered `T0–T5` models) with a crimson shield blocking unauthorized gunfire, **Hacking Device**, **Liquidation Code**, and **Spore Vivarium**.
  - **Prototype Assembly Bench** with multi-stage assembly workflows.
  - **11 Advancements** guiding progression from first core activation to `Citadel T5`, `Kinetic MK2`, `Proto-Core Liquidation`, and `Ark Evacuation`.
- **Full Localization:** Complete `en_us` and `ru_ru` translation parity (`348` keys each).

---

## Progression Overview

1. **Bootstrap (`T0 → T1`):** Place your **Base Core**, establish basic power generation (or wire a **Create Kinetic Input**), and bring the Tier 1 multiblock online.
2. **Stabilize & Automate:** Add a **Core Cooling Unit**, **Drone Hangar**, **Sensor Radar**, **Shield Gates**, and **Outpost Nodes** to expand coverage and logistics.
3. **Industrialize:** Use the **Kinetic Expander Card** to upgrade your Create Kinetic Input (`T0` → `MK2 3×2×1`), connect a **Diesel ATS Controller** for blackouts, and recover **Relic Generators** or black boxes.
4. **Breach & Evacuate:** Locate an **Infected Proto-Core**, crack its firewall with a **Hacking Device**, execute the **Liquidation Code**, push toward **Citadel T5**, and prepare the **Ark** evacuation.

---

## Dependencies & Optional Compatibility

| Mod | Requirement | Link | Integration Details |
|---|---|---|---|
| **GeckoLib** | **Required** (`4.9.6`) | [Modrinth](https://modrinth.com/mod/geckolib) | 3D animated models for blocks, items, and drones |
| **Create** | Optional | [Modrinth](https://modrinth.com/mod/create) | Kinetic Input (`T0` & `MK2 3×2×1`) RPM → FE conversion, cooling pipes, `create:non_breakable` tag protection |
| **TaCZ (Timeless and Classics Zero)** | Optional | [Modrinth](https://modrinth.com/mod/timeless-and-classics-zero) | Forcefield & Infected Core crimson shield bullet interception (`tacz_turrets` compat hooks included) |
| **Cold Sweat** | Optional | [Modrinth](https://modrinth.com/mod/cold-sweat) | Climate dome thermal regulation, overheat hazards, and dome airlock transition feedback |
| **Fungal Infection: Spore** | Optional | [Modrinth](https://modrinth.com/mod/fungal-infection-spore) | Threat detection, infection/madness curing, cryo damage, cable sabotage, Proto-Core synergy |
| **The Hordes** | Optional | [Modrinth](https://modrinth.com/mod/the-hordes) | Radar/drone threat recognition, horde spawn hooks, grid sabotage events |
| **Jade** | Optional | [Modrinth](https://modrinth.com/mod/jade) | In-world status overlays on Base Core, power poles, cooling units, and ATS controller |
| **Carry On** | Optional | [Modrinth](https://modrinth.com/mod/carry-on) | Multiblock & critical block protection via `carryon:block_blacklist` |
| **FTB Teams** | Optional | [CurseForge](https://www.curseforge.com/minecraft/mc-mods/ftb-teams-forge) *(not on Modrinth)* | Automatic ally/team access sharing for cores, radars, and tactical terminals |

---

## Admin & Debug Commands

- `/basenexus status` — Inspect the nearest Base Core, power pole, or vivarium.
- `/basenexus test <event>` — Trigger test scenarios (`blackout`, `overheat`, `vivarium_breach`, `orbital_pod`, `pole_overload`, `infected_breach`, `black_box`, `ark_evac`, `upgrade_finish`, `self_destruct_abort`).
- `/basenexus dump [target]` — Export hitboxes, multiblock parts, and asset paths for inspection.

---

## Known Issues (`1.0.0-alpha.1`)

- **Placeholder Audio Files:** 6 short `.ogg` sound effects (`mob_teleport`, `shield_hum`, `gate_open`, `gate_close`, `siren_alarm`, `shield_disable`) are currently short placeholder clips queued for replacement by full SFX assets. The main themes (`self_destruct.ogg`, `infected_liquidation.ogg`) are already complete.
- **Russian Voice Lines:** Default C.A.S.S.I.E. intercom voice is English (`EN`); the `RU` pack currently uses placeholder clips and can be toggled between `EN` / `RU` / `OFF` in the mod config screen.
- **Alpha Runtime Testing:** Some cross-mod combinations (especially `tacz_turrets` trust APIs, dedicated server edge cases, and newly added `1.0.0-alpha.1` advancements/MK2 upgrades) need broader community playtesting — please report bugs with `latest.log` on GitHub.
- **Optional PlayerAnimator:** Listed as optional client dependency, currently detected without active animation overrides.

---

## Content Disclosures

- **AI-Assisted Development:** Parts of the mod's Java codebase, refactoring, documentation, and text drafts were created or assisted using AI coding tools, then reviewed, structured, and integrated by the author (`Kaito-Seirin`).
- **3D & Visual Assets:** Block, item, and entity visual renders/textures include **Blender Cycles**-rendered assets paired with GeckoLib `.geo.json` models and glowmasks.
- **Voice / Audio:** Intercom voice lines (`EN`/`RU` packs) were synthesized with TTS tooling as interim audio; final replacement SFX specs are tracked openly in `docs/AUDIO_SPEC.md`.

---

## License

Released under the **MIT License** — see [LICENSE](https://github.com/Kaito-Seirin/basenexus/blob/main/LICENSE).

---

## Компактное описание на русском (RU — для сообщества / зеркал)

**Base Nexus (`1.0.0-alpha.1`)** — кооперативный sci-fi мод на оборону базы для **Minecraft `1.21.1` (NeoForge + GeckoLib)**, созданный для техно- и апокалипсис-сборок.

- **Эволюционирующее Ядро базы (`T0–T5`):** мультиблок с FE-буфером, строительными лесами апгрейда, безопасным переносом мешающих блоков (`MultiblockRelocator`), защитным куполом, воротами щита (`1×2`, `2×3`, `4×4`, `6×5`), капсулой «Орфей» и сохраняемой самоликвидацией с интеркомом C.A.S.S.I.E. (`EN` / `RU` заглушки / `ВЫКЛ`).
- **Энергосеть и резервное питание:** опоры `LV`/`MV`/`HV`, подземные/наземные кабели, контроллер АВР (`DieselAtsController`), реликтовые генераторы (опциональный крафт через `allowCraftRelicGenerators`) и саботаж линий со стороны мобов `Spore` / `The Hordes`.
- **Дроны, эндгейм и прогрессия:** автономные дроны, чёрные ящики, эвакуационный «Ковчег», **Заражённое Прото-Ядро (`T0–T5`)**, виварий, **`11` достижений** и полная локализация **`EN`/`RU` (`348` ключей)**.
- **Опциональная совместимость:** `Create` (вкл. `Kinetic Input MK2 3×2×1`), `TaCZ`, `Cold Sweat` (термокупол и airlock), `Spore`, `The Hordes`, `Jade`, `Carry On` и `FTB Teams` (CurseForge).
- **Статус:** первая публичная альфа (`alpha`); 6 коротких `.ogg` SFX и часть RU-озвучки пока остаются временными заглушками. Код/тексты частично создавались с помощью ИИ, визуалы включают рендеры из **Blender Cycles**. Лицензия: **MIT**.
