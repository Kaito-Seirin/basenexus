# Трекер багов и рисков (BUG_TRACKER)

**Актуализация:** `25.12.2026` (по итогам аудитов, точечных фиксов Этапов 1–4 и проверок `check_server_safety.py`).

## Закрытые и проверенные пункты

| ID | Компонент | Статус | Что сделано / проверено |
|---|---|---|---|
| BUG-01 | Клиентские импорты вне `client/` | Закрыт | Подтверждено `tools/check_server_safety.py`: `0` нарушений (единственный клиентский класс вне `client/` — `RtsCameraMixin` в секции `"client"` `basenexus.mixins.json`). |
| BUG-02 | `ContainerData` 16-bit обрезка | Закрыт | `ControlTerminalMenu` и `TacticalTableMenu` используют 32-bit сплит; `ShieldGateBlockEntity`/`ShieldGateMenu` расширены с `8` до `10` слотов (hi/lo маска для `shieldHp`/`maxShieldHp`). |
| BUG-03 | Потеря FE при загрузке чанка | Закрыт | `PowerPylonBlockEntity`, `NexusCapacitorBlockEntity`, `CreateKineticInputBlockEntity` используют `setStoredEnergy(...)` в `loadAdditional`. |
| BUG-04 | `ShieldGateBlockEntity.setRemoved()` | Закрыт | `setRemoved()` только снимает регистрацию ворот; разбор рамки идёт в `onRemove()`; `gateDummies` сохраняются в NBT. |
| BUG-05 | `HoloTacticalTableBlockEntity` actionId | Закрыт | `4 -> STEALTH`, `5 -> OVERDRIVE`, `7 -> miniDomeActive` соответствуют `BaseCoreBlockEntity.handleAction`. |
| BUG-06 | Отсутствующие `blockstates/*.json` | Закрыт | Все `36` зарегистрированных блоков имеют валидные `blockstates/*.json` (`decon_chamber_controller.json`). |
| BUG-07 | Права `SensorRadar` / `HoloTacticalTable` | Закрыт | Проверки `isOwnerOrAlly` и `!sp.isCreative()` присутствуют при открытии меню. |
| BUG-08 | Маска модулей (`AUTO_DESTRUCT`) | Закрыт | `moduleEnabledMask = ~0` (включает все модули по умолчанию). |
| BUG-09 | Несовместимость `CLIMATE` / `CRYO` | Закрыт | `BaseCoreBlockEntity`: проверка в `modules.canPlaceItem` и запрет одновременного включения в `toggleModule` (без удаления предметов из старых миров). |
| BUG-10 | Автоликвидация на сломанном ядре | Закрыт | Проверка `coreHp > 0` перед запуском `AUTO_DESTRUCT`. |
| BUG-12 | `RtsBuilderCameraHandler` | Закрыт | Пропуск системных экранов, сброс `rtsActive` при выходе из мира, при `DeathScreen`/`DisconnectedScreen` и `isDeadOrDying()`. |
| BUG-13 | `shieldShapeMode` (Куб / Контур) | Закрыт | `BaseProtectionEvents` использует `ShieldShapeHelper`. |
| BUG-14 | Ежетиковый BFS / кластеры энергии | Закрыт | `CreateKineticInput` не принимает внешний FE; троттлинг `EnergyCollector` (`20–24` т), staggered балансировка и кеш ядра в `NexusCapacitor`. |
| BUG-15 | `BaseCoreBlockEntity.powerNearbyTurrets` | Закрыт | Скан `betweenClosed` (~80k блоков) заменён на обход загруженных `LevelChunk.getBlockEntities()`. |
| BUG-16 | `RadarScreen` лаги и фильтры мобов | Закрыт | Кеш высот + кеш `RadarBlip` (`250ms`) + `ModIntegrations.isHostileThreat` (`Spore`/`The Hordes`). |
| BUG-17 | `SensorRadarBlockEntity` | Закрыт | `deployEmergencyDrones` использует `ModIntegrations.isHostileThreat` (вкл. `The Hordes`). |
| BUG-18 | Шаг `dx += 2` / `dz += 2` | Закрыт | В серверных сканах `DroneBuildQueue` и `NexusCapacitorBlockEntity` используется шаг `1`. |
| BUG-19 | `ModIntegrations.hasDefenseTurrets()` | Закрыт | Распознаёт `tacz_turrets`. |
| BUG-20 | NBT-сохранение | Закрыт | `deathGraceUntil`, `DroneBuildQueue` (вкл. `stallRetries`), `SelfDestructSequence.armed`/`armedTimer`; мицелий заменяется с `Block.UPDATE_ALL`. |
| BUG-21 | Теги `CarryOn` и `Create` | Частично закрыт | `carryon:block_blacklist` (`25` блоков) и `create:non_breakable` (`32` блока) обновлены и провалидированы. |

## Открытые / на решение владельца

| ID | Компонент | Описание |
|---|---|---|
| OPEN-01 | `BaseNexusConfig` (`BUG-22`) | 17 из 18 опций подключены (плюс добавлена `VOICE_LANGUAGE`); `ALLOW_CRAFT_RELIC_GENERATORS` не имеет рецепта крафта — ожидает решения владельца. |
| OPEN-02 | `SelfDestructSequence` | Активный пошаговый кратер (`meltdownActive`, `craterStep`, `cableMeltQueue`) не сериализуется в NBT при рестарте сервера прямо посреди расплава. |
| OPEN-03 | `GridSabotageHandler` | Текстовое сообщение `[САБОТАЖ]` пока через `Component.literal` (стоит вынести в `lang/*.json`). |
| OPEN-04 | `BaseProtectionEvents` | Неиспользуемый приватный метод `segmentIntersectsSphere` (мёртвый код). |
| OPEN-05 | Ассеты (`.png` / `.ogg`) | Требуется ручная/внешняя замена заглушечных иконок (`bio_containment_capsule.png`, `core_upgrader_t1..t5.png` и др.) и коротких звуков (`mob_teleport.ogg`, `shield_hum.ogg`). |
