# Статус проекта BaseNexus

**Дата последнего обновления:** 25.12.2026  
**Версия:** `6.0.0` (Minecraft `1.21.1`, NeoForge `21.1.77`, Java `21`, GeckoLib `4.9.6`)

## 1. Общие сведения (подтверждённые факты)
- **Кодовая база:** `203` Java-файла (`src/main/java/com/basenexus/`, включая `GridSabotageHandler` и опциональный `BaseNexusJadePlugin`).
- **Репозиторий:** Git (`https://github.com/Kaito-Seirin/basenexus.git`, ветка `main`).
- **Серверная безопасность:** `tools/check_server_safety.py` — `0` нарушений (клиентские импорты изолированы в `com.basenexus.client` и клиентском `RtsCameraMixin`).
- **Инструменты проверки:** добавлена команда `/basenexus dump [target]` и оффлайн веб-стенд `tools/preview/` (Three.js + хитбоксы + мультиблок + GUI + аудио-таймлайн).

## 2. Статус систем

| Система | Статус | Примечания |
|---|---|---|
| Ядро базы (`BaseCoreBlockEntity`) | Обновлено | T0–T5, модули с проверкой несовместимости (`CLIMATE` ↔ `CRYO`), одноразовая капсула «Орфей» (`<= 12%` HP, `T1+`), протокол «Феникс», `powerNearbyTurrets` через `LevelChunk.getBlockEntities()`. |
| Защитный купол и ворота (`BaseProtectionEvents`, `ShieldGateBlockEntity`) | Обновлено | `ShieldShapeHelper` учитывает `shieldShapeMode`; `ShieldGateMenu` переведён на 32-bit `ContainerData` (10 слотов); `setRemoved()` не разбирает мультиблок. |
| Энергосеть и `ATS` | Обновлено | Троттлинг BFS в `EnergyCollector`/`NexusCapacitor`, кеш `cachedCorePos`, мгновенное пробуждение `DieselAtsController.wakeForBlackout(...)`, `GridSabotageHandler` (`Spore`/`The Hordes`). |
| Озвучка интеркома (`ClientSelfDestructVoice`) | Обновлено | По умолчанию **EN**, переключение **`EN` / `RU` (заглушки) / `ВЫКЛ`** в `BaseNexusConfigScreen`. Строгая неперебиваемая FIFO-очередь; `41` RU + `41` EN `.wav` на месте. |
| Дроны, ангар и чёрный ящик | Обновлено | 3D-рендер `drone_hangar` в руке (`BaseNexusClient` + `builtin/entity`); доработаны `drone_hangar.geo.json`, `ark_cargo_drone.geo.json`; мини-событие чёрного ящика со спавном патруля `14–22` блока и бонусным редким лутом. |
| 3D-модели и предметы | Обновлено | Исправлены `.geo.json` (`infected_core`, `core_cooling_unit`, `drone_hangar`, `ark_cargo_drone`, `hacking_device`, `liquidation_code`) и `models/item/*.json`. Процедурная генерация `.png`/`.ogg` запрещена. |
| Интеграции сборки | Обновлено | `create:non_breakable` (`32` блока), `carryon:block_blacklist` (`25` блоков), `tacz_turrets` в `ModIntegrations`, опциональный `BaseNexusJadePlugin` (`Jade 15.11.0+neoforge`). |
| Радар, тактический стол, RTS | Обновлено | Права `isOwnerOrAlly` проверены; `RadarScreen` кеширует `RadarBlip` (`250ms`); `RtsBuilderCameraHandler` выходит из RTS при смерти/отключении. |

## 3. Остаётся проверить вручную / доработать
- **Рантайм-тестирование в игре и на Dedicated Server:** визуальный рендер 6 обновлённых `.geo.json`, 3D `drone_hangar`, работа `EN`/`RU` очереди голоса, `Jade`-плашки, `Orpheus`, `GridSabotageHandler` и чёрного ящика.
- **Замена заглушечных `.png` / `.ogg` (внешними инструментами):** см. список в ТЗ (`bio_containment_capsule.png`, `core_upgrader_t1..t5.png`, тактические 2D-иконки, `mob_teleport.ogg`, `shield_hum.ogg`).
- **Опционально:** `BaseNexusConfig.ALLOW_CRAFT_RELIC_GENERATORS` (пока без рецепта в `data/basenexus/recipe/` — ждёт решения владельца) и локализация хардкодной строки `[САБОТАЖ]` в `GridSabotageHandler.java`.
