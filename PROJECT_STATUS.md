# Статус проекта BaseNexus

**Дата последнего обновления:** 27.12.2026  
**Версия:** `1.0.0-alpha.1` (Minecraft `1.21.1`, NeoForge `21.1.77`, Java `21`, GeckoLib `4.9.6`)  
**Автор:** `Kaito-Seirin` | **Лицензия:** `MIT` ([LICENSE](LICENSE))

## 1. Общие сведения (подтверждённые факты)
- **Кодовая база:** `212` Java-файлов (`src/main/java/com/basenexus/`), включая `NexusAdvancements`, `ConfigFlagCondition`, `IEnergyPortMaster`, `MultiblockRelocator`, `KineticInputUpgraderItem`, `CoreBeamRenderHelper`, `UpgradeScaffoldRenderer`, `GridSabotageHandler` и опциональный `BaseNexusJadePlugin`.
- **Репозиторий:** Git (`https://github.com/Kaito-Seirin/basenexus.git`, ветка `main`).
- **Серверная безопасность:** `tools/check_server_safety.py` — `0` нарушений (`checked=138`, `skipped_client_pkg=73`, `skipped_client_mixins=1`).
- **Локализация:** `en_us.json` — `348` ключей, `ru_ru.json` — `348` ключей (полный паритет, расхождений `0`).
- **Прогрессия (Advancements):** `11` достижений в `src/main/resources/data/basenexus/advancement/` (`root`, `tier_1_online`, `cooling_online`, `drone_hangar`, `outpost_network`, `kinetic_mk2`, `relic_finder`, `firewall_breach`, `proto_liquidated`, `ark_evac`, `citadel_t5`) с серверным хелпером `NexusAdvancements`.
- **Инструменты проверки:** команда `/basenexus dump [target]`, `/basenexus test <event>`, оффлайн веб-стенд `tools/preview/` (Three.js + хитбоксы + мультиблок + GUI + аудио-таймлайн) и студия `tools/studio/`.

## 2. Пройденные этапы

| Этап | Содержание | Статус |
|---|---|---|
| **v11** | Центровка 3D-моделей, физические FE-кабели, переработка Заражённого Прото-Ядра (`infected_core_t0..t5`). | Завершено |
| **Post-v11 hotfix** | Исправления поворотов (rotation) в рендерах, потокобезопасность / защита от CME (`ConcurrentHashMap` в трекерах контроллеров и состояний), доработка 3D-предметов и оффсетов кристаллов/основ. | Завершено |
| **V12** | Закрыт `OPEN-02` (NBT-сериализация активного кратера и очереди расплава кабелей в `SelfDestructSequence`: `SdMeltdown`, `SdCraterStep`, `SdCraterMaxR`, `SdCablesMelted`, `SdMeltQueue`, `SdMeltVisited`). Закрыт `OPEN-03` (ключ `message.basenexus.sabotage.pole_damaged` в `GridSabotageHandler`). Паритет `en_us.json` / `ru_ru.json` (`348`/`348`). Packet 4b: `ConfigFlagCondition` (`basenexus:config_flag`) и рецепты реликтовых генераторов под флагом `allowCraftRelicGenerators`, `kinetic_expander_card` + `kinetic_input_mk2` (`3×2×1`), `IEnergyPortMaster`, `MultiblockRelocator`, `UpgradeScaffoldRenderer`, `ColdSweatCompat.trackDomeAirlock`, хуки `InfectedCoreEvents` для TaCZ. `11` достижений (`NexusAdvancements`). Спецификация звука [docs/AUDIO_SPEC.md](docs/AUDIO_SPEC.md). | Завершено |
| **V13** | Подготовка альфа-релиза: `mod_version=1.0.0-alpha.1`, `mod_authors=Kaito-Seirin`, добавлен файл `LICENSE` (MIT), обновлены `PROJECT_STATUS.md`, `CHANGELOG.md` и черновик страницы Modrinth [docs/MODRINTH_PAGE.md](docs/MODRINTH_PAGE.md). | Завершено |

## 3. Статус систем

| Система | Статус | Примечания |
|---|---|---|
| Ядро базы (`BaseCoreBlockEntity`) | Обновлено | T0–T5, `UpgradeScaffoldRenderer` и затемнение кристалла при апгрейде, `MultiblockRelocator` (безопасная расчистка площадки без уничтожения Create/BlockEntity), несовместимость `CLIMATE` ↔ `CRYO`, капсула «Орфей», протокол «Феникс». |
| Самоликвидация (`SelfDestructSequence`) | Обновлено | Полное сохранение/восстановление состояния активного кратера и очереди расплава кабелей (`OPEN-02` закрыт). Интерком C.A.S.S.I.E. (`EN` по умолчанию / `RU` заглушки / `ВЫКЛ`). |
| Защитный купол и ворота (`BaseProtectionEvents`, `ShieldGateBlockEntity`) | Обновлено | `ShieldShapeHelper`, 32-bit `ContainerData` (10 слотов), `ColdSweatCompat.trackDomeAirlock` с очисткой на login/logout, перехват TaCZ по `InfectedCoreEvents`. |
| Энергосеть, `Create` и `ATS` | Обновлено | `IEnergyPortMaster` для dummy-портов FE, `kinetic_expander_card` (апгрейд T0 → MK2 `3×2×1`), рецепты `relic_solar_array`/`relic_rtg_core`/`quantum_core_tap` через `basenexus:config_flag`, локализованный `GridSabotageHandler` (`OPEN-03` закрыт). |
| Прото-Ядро и биоугроза (`InfectedCoreBlockEntity`) | Обновлено | Тиры `infected_core_t0..t5` (`.geo.json` + `.animation.json`), защита багрового щита от TaCZ (`shouldBlockGunDamage` / `shouldBlockAmmoHit`), достижения `firewall_breach` и `proto_liquidated`. |
| Дроны, ангар и чёрный ящик | Обновлено | 3D-рендер `drone_hangar` в руке, роли дронов, мини-событие чёрного ящика с патрулём (`14–22` блока) и редким лутом. |
| Интеграции сборки | Обновлено | `create` (`kinetic_input` T0/MK2, `non_breakable`), `jade` (`BaseNexusJadePlugin`), `cold_sweat` (airlock + термоконтур), `tacz` / `tacz_turrets`, `spore` / `thehordes`, `ftbteams`, `carryon`. |

## 4. Остаётся проверить вручную / доработать
- **Рантайм-тестирование `1.0.0-alpha.1` (клиент + Dedicated Server):** проверка `11` достижений, апгрейда `kinetic_input` T0→MK2, `MultiblockRelocator`, восстановления кратера `SelfDestructSequence` после перезапуска сервера, `ColdSweat` airlock-переходов, `InfectedCore` против TaCZ, `Jade`-оверлеев и `EN`/`RU` очереди голоса.
- **Замена заглушечных `.ogg` (внешними инструментами):** `6` коротких SFX согласно [docs/AUDIO_SPEC.md](docs/AUDIO_SPEC.md) (`mob_teleport.ogg`, `shield_hum.ogg`, `gate_open.ogg`, `gate_close.ogg`, `siren_alarm.ogg`, `shield_disable.ogg`). Готовые треки: `self_destruct.ogg`, `infected_liquidation.ogg`.
- **Остаток по визуальным ассетам:** проверить финальную замену оставшихся заглушечных иконок (см. трекер багов [docs/BUG_TRACKER.md](docs/BUG_TRACKER.md)).
- **Примечание перед публикацией на Modrinth:** пересобрать релизный JAR с `1.0.0-alpha.1` (`.\build.bat`), проверить все ссылки совместимости на странице [docs/MODRINTH_PAGE.md](docs/MODRINTH_PAGE.md) и выбрать нужные скриншоты/иконку.
