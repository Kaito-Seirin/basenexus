# Карта модов и интеграций (MOD_LIST)

Данные сопоставлены по `build.gradle`, `neoforge.mods.toml`, `ModIntegrations.java`, `BaseProtectionEvents.java`, `ColdSweatCompat.java`, `CreateCompat.java` и логу `Новая папка/latest.log` (от `19.12.2026`).

## 1. Прямые зависимости сборки (`build.gradle` / `neoforge.mods.toml`)
- **GeckoLib** `4.9.6` (`required`, `BOTH`) — активно используется для моделей/анимаций блоков, предметов и `NexusDroneEntity`.
- **Create** `6.0.10-280:slim` (`compileOnly`) + **Ponder** `1.0.82+mc1.21.1` + **Flywheel API** `1.0.6` — используется при наличии Create в `CreateCompat` (`kinetic_input`).
- **PlayerAnimator** `[2.0.0,)` (`optional`, `CLIENT` в `neoforge.mods.toml`) — определяется в `ModIntegrations.hasPlayerAnimator()`, но в коде не используется.

## 2. Мягкие интеграции в коде (`ModIntegrations` и `data/`)

| Мод / ID | Подтверждён в логе модпака | Статус интеграции в BaseNexus |
|---|---|---|
| `create` | Да | **Реализована:** блок `kinetic_input` (`CreateKineticInputBlockEntity`), конвертация RPM→FE, тег `data/create/tags/block/non_breakable.json` (неполный: только 5 блоков). |
| `cold_sweat` | Да (`ColdSweat=true`) | **Реализована:** `ColdSweatCompat` через рефлексию (`CORE`, `WORLD`, `BASE` traits). Подтверждено в `latest.log`. |
| `tacz` | Да (`TaCZ=true`) | **Реализована:** рефлексионные хуки `EntityHurtByGunEvent$Pre` и `AmmoHitBlockEvent`, перехват namespace `tacz` в `BaseProtectionEvents`. |
| `spore` / `sporewithin` | Да (`Spore=true`) | **Реализована:** распознавание сущностей, эффектов заражения и безумия (`isSporeEntity`, `isBioInfectionEffect`, `isMadnessEffect`), крио-урон и очистка мицелия/блоков Spore. |
| `hordes` / `thehordes` | Да (`mod/hordes`) | **Реализована:** `isHordeEntity`, `isBioInfectionEffect`, рефлексионный хук `HordeFindSpawnPosEvent`. |
| `ftbteams` | Да (`FTBTeams=true`) | **Реализована:** `areTeammates()` через `FTBTeamsAPI` (рефлексия). |
| `createbigcannons`, `createdefensive`, `ritchiesprojectilelib` | Да (`latest.log`) | **Частично:** фильтрация снарядов по namespace в `BaseProtectionEvents.isModdedProjectile()`. |
| `tacz_turrets` (`defenseturrets`/`turrets`) | В логе: `mod/tacz_turrets` | **Сломан детект:** `ModIntegrations.hasDefenseTurrets()` проверяет только `defenseturrets` и `turrets`, не распознаёт `tacz_turrets`. |
| `carryon` | Да (`CarryOn=true`) | **Частично:** `data/carryon/tags/block/block_blacklist.json` содержит все 13 блоков; `entity_blacklist.json` пуст (`[]`). |
| `enhancedai`, `jade`, `createaddition` | Да (`latest.log`) | **Не реализовано:** присутствуют только проверки `has*()` в `ModIntegrations.java`. |

## 3. Предположения / Непроверено
- Неизвестно, какие именно сущности из `spore`/`sporewithin` и `hordes` не наследуют `net.minecraft.world.entity.monster.Enemy` (влияет на `RadarScreen` и `SensorRadarBlockEntity.handleRadarAction`).
- Не проверялась в рантайме совместимость с `tacz_turrets` (методы `addTrustedPlayer`/`addToWhitelist`/`addAlly`/`trustPlayer`).
