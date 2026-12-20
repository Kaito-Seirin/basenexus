# Трекер багов и рисков (BUG_TRACKER)

Все записи основаны на подтверждённых фактах read-only аудита от `20.12.2026`. Ни один баг не удалён и не занижен.

## Критичные (CRITICAL)

| ID | Компонент | Описание проблемы | Статус |
|---|---|---|---|
| BUG-01 | `RtsBuilderToolItem`, `NexusPackets`, `BaseNexusMod`, `CreateCompat`, `CreateKineticInputRenderer` | Прямые импорты клиентских классов (`Minecraft`, `RtsBuilderCameraHandler`, `ControlTerminalScreen`, рендереры) в не-клиентских пакетах — высокий риск падения Dedicated Server (`ClassNotFoundException`). | Открыт |
| BUG-02 | `ControlTerminalMenu`, `TacticalTableMenu`, `BaseCoreBlockEntity` | Значения `energyStored`, `getMaxEnergy()` (до 3M) и потенциально `shieldHp` передаются через `ContainerData` и обрезаются сетевым протоколом до 16-bit `short` (`-32768..32767`). | Открыт |
| BUG-03 | `PowerPylonBlockEntity`, `NexusCapacitorBlockEntity`, `CreateKineticInputBlockEntity` | В `loadAdditional`/`read` восстановление энергии идёт через `storage.receiveEnergy(e, false)`, что обрезает запас до `TRANSFER_RATE` (10k из 25k, 15k из 500k, 2k из 16k) при перезагрузке чанка. | Открыт |
| BUG-04 | `ShieldGateBlockEntity` | `setRemoved()` вызывает `MultiblockHelper.disassembleBox(sl, gateDummies)` — при выгрузке чанка (а не только при разрушении блока) рамка ворот удаляется; `gateDummies` не сохраняются в NBT. | Открыт |
| BUG-05 | `HoloTacticalTableBlockEntity` | В `handleTacticalAction` кнопки 4 («Стелс»), 8 («Овердрайв») и 9 («Авар. купол») вызывают неверные `actionId` на ядре (no-op или переключение формы щита). | Открыт |
| BUG-06 | `energy_collector`, `nexus_capacitor`, `energy_floor_plate`, `energy_cable`, `sensor_radar`, `holo_tactical_table`, `power_pylon` | Отсутствуют `blockstates/*.json`. Блоки с `RenderShape.MODEL` отображаются в мире как фиолетово-чёрный куб missing model. | Открыт |

## Высокие (HIGH)

| ID | Компонент | Описание проблемы | Статус |
|---|---|---|---|
| BUG-07 | `SensorRadarBlock`, `HoloTacticalTableBlock`, `NexusPackets` | Нет проверки `isOwnerOrAlly` (и дистанции в пакетах радара) — любой игрок может управлять чужим радаром и тактическим столом и тратить FE ядра. | Открыт |
| BUG-08 | `BaseCoreBlockEntity` | `moduleEnabledMask = 0b111111` (6 бит) — 7-й модуль `AUTO_DESTRUCT` (бит 6) отключён по умолчанию. | Открыт |
| BUG-09 | `BaseCoreBlockEntity` | `areModulesIncompatible(CLIMATE, CRYO)` нигде не вызывается; оба модуля можно вставить одновременно. | Открыт |
| BUG-10 | `BaseCoreBlockEntity` | При летальном уроне по ядру (`coreHp <= 0`) с активным `AUTO_DESTRUCT` запускается 132.8-секундный отсчёт самоликвидации на уже сломанном ядре. | Открыт |
| BUG-11 | `NexusDroneEntity`, `SensorRadarBlockEntity`, `DroneBuildQueue` | `NexusDroneEntity` нигде не спавнится (радар спавнит `EntityType.ALLAY`); `Role.BUILDER` пустой; `DroneBuildQueue.enqueue()` имеет 0 вызовов. | Открыт |
| BUG-12 | `RtsBuilderToolItem`, `RtsBuilderCameraHandler` | `Shift+ПКМ` по ядру не сохраняет привязку в NBT предмета. `ScreenEvent.Opening` отменяет **все** экраны (вкл. паузу/чат/смерть/дисконнект); `rtsActive` не сбрасывается при выходе из мира; WASD двигает персонажа. | Открыт |
| BUG-13 | `BaseProtectionEvents`, `BaseCoreRenderer` | `shieldShapeMode` (Куб / Контур) игнорируется физикой и рендером купола — всегда используется сфера. | Открыт |

## Средние (MEDIUM)

| ID | Компонент | Описание проблемы | Статус |
|---|---|---|---|
| BUG-14 | `EnergyCableBlockEntity`, `NexusCapacitorBlockEntity`, `EnergyCollectorBlockEntity` | Ежетиковый BFS на каждом блоке; в `NexusCapacitorBlockEntity` условие `cluster.get(0) == be` всегда `true` (каждый блок запускает балансировку). Кабели могут вытягивать FE друг из друга/конденсаторов, а `CreateKineticInputBlockEntity` принимает внешний FE. | Открыт |
| BUG-15 | `BaseCoreBlockEntity.powerNearbyTurrets` | Скан `BlockPos.betweenClosed` радиусом до 36 блоков (~80 000 блоков) каждую секунду при активном бэкапе. | Открыт |
| BUG-16 | `RadarScreen` | ~700 вызовов `getHeight()` каждый кадр рендера; список целей/точки на радаре проверяют только `Enemy`, игнорируя Spore/Hordes без интерфейса `Enemy`. | Открыт |
| BUG-17 | `SensorRadarBlockEntity` | `handleRadarAction` (подсветка) проверяет только `Enemy` (без Spore/Hordes). `generatePoiSignal` генерирует случайные координаты вместо поиска реальных структур. | Открыт |
| BUG-18 | `DroneBuildQueue`, `NexusCapacitorBlockEntity` | Поиск сундуков/накопителей с шагом `dx += 2`, `dz += 2` пропускает половину блоков. | Открыт |
| BUG-19 | `ModIntegrations` | `hasDefenseTurrets()` ищет `defenseturrets`/`turrets`, но в модпаке стоит `tacz_turrets`. | Открыт |
| BUG-20 | `BaseCoreBlockEntity`, `DroneBuildQueue`, `SelfDestructSequence` | Не сохраняются в NBT: `deathGraceUntil`, `DroneBuildQueue`, `SelfDestructSequence.armed`/`armedTimer`. Замена мицелия использует `Block.UPDATE_CLIENTS` вместо `UPDATE_ALL`. | Открыт |
| BUG-21 | Ресурсы (`lang`, `recipe`, `tags`) | Отсутствуют переводы для 7 новых блоков, 2 контейнеров и 1 субтитра; нет рецептов для 7 блоков и `module_emergency`; в `non_breakable.json` и `nexus_multiblock.json` не внесены 8 новых блоков; `carryon/entity_blacklist.json` пуст. | Открыт |
| BUG-22 | `BaseNexusConfig` | 5 из 9 опций (`RENDER_CORE_BEAMS`, `SHOW_TELEMETRY_HUD`, `ENERGY_MULT`, `COOLDOWN_MULT`, `NEXUS_SFX_VOLUME`) нигде не читаются. | Открыт |
| BUG-23 | `BaseCoreBlockEntity`, `HoloTacticalTableBlockEntity` | `isStealthActive()` и `isMiniDomeActive()` — заглушки (`false`); `fillContainerData()` — пустой метод. | Открыт |
