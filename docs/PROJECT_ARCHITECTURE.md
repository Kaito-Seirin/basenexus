# Архитектура проекта BaseNexus

Документ описывает фактическую архитектуру проекта по результатам read-only аудита от `20.12.2026`.

## 1. Общая структура пакетов (`com.basenexus`)

```text
com.basenexus
├── BaseNexusMod.java            # Точка входа, DeferredRegister, Capabilities, клиентские расширения
├── block/                       # Блоки, BlockEntity, мультиблоки, реестр ядер, очередь дронов, самоликвидация
├── client/                      # GeckoLib-модели/рендереры, Screen-классы, RTS-камера, конфиг-экран
├── compat/                      # Интеграции: ModIntegrations, ColdSweatCompat, compat/create/*
├── config/                      # BaseNexusConfig (COMMON ModConfigSpec)
├── entity/                      # NexusDroneEntity
├── event/                       # BaseProtectionEvents (щит, коллизии, снаряды, спавн, взрывы, TaCZ/Hordes)
├── item/                        # Инструменты, КПК, апгрейдеры, модули, RTS-пульт
├── menu/                        # AbstractContainerMenu для 4 GUI
├── mixin/                       # RtsCameraMixin (client-only)
└── network/                     # NexusPackets (6 CustomPacketPayload)
```

## 2. Основные подсистемы и потоки данных

### 2.1. Ядро и мультиблок (`BaseCoreBlockEntity`, `BaseCoreRegistry`, `MultiblockHelper`)
- `BaseCoreRegistry` хранит `WeakHashMap<Level, Set<BlockPos>>` для активных ядер, ворот щита и энергостолбов. Регистрация происходит в `onLoad()`, удаление — в `setRemoved()`.
- `BaseCoreBlockEntity` поддерживает тиры `0..3` (`MAX_TIER = 3`). При переходе T0→T1 ядро поднимается на 1 блок вверх и строит мультиблок из `NexusDummyBlock`.
- `NexusDummyBlockEntity` хранит `masterPos` и делегирует `EnergyStorage`, коллизии/шейпы и взаимодействия мастер-блоку (`BaseCoreBlockEntity` или `IMultiblockMaster`: `SensorRadarBlockEntity`, `HoloTacticalTableBlockEntity`, `PowerPylonBlockEntity`).

### 2.2. Система защиты и купола (`BaseProtectionEvents`, `ShieldGateBlockEntity`)
- `BaseProtectionEvents` подписан на `NeoForge.EVENT_BUS`:
  - `EntityTickEvent.Pre` / `Post`: перехват снарядов (ванильных и модовых по namespace), остановка навигации мобов и физическое выталкивание сущностей на границе сферы.
  - `ProjectileImpactEvent`, `LivingIncomingDamageEvent`, `LivingDamageEvent.Pre`, `ExplosionEvent.Detonate`: поглощение урона щитом, защита союзников и блоков внутри сферы.
  - `MobSpawnEvent.PositionCheck`, `FinalizeSpawnEvent`, `LivingDestroyBlockEvent`, `EntityMobGriefingEvent`, `LivingChangeTargetEvent`: запрет спавна и грифинга внутри радиуса ядра.
  - Рефлексионные хуки для TaCZ (`EntityHurtByGunEvent$Pre`, `AmmoHitBlockEvent`) и The Hordes (`HordeFindSpawnPosEvent`).
- `ShieldGateBlockEntity` создаёт проход в сфере (`findOpenGateAt`), имеет авто-режим, био-карантин (`hasBioInfection`) и платную дезинфекцию.

### 2.3. Энергосеть и совместимость с Create
- **Генераторы:** `EnergyCollectorBlockEntity` (небо/гроза + кластерная синергия) и `CreateKineticInputBlockEntity` (наследник `KineticBlockEntity` из Create, конвертация RPM→FE).
- **Транспорт и буфер:** `EnergyCableBlockEntity` (BFS до 192 узлов), `PowerPylonBlockEntity` (ретрансляция к ядру по сети столбов в радиусе 24 блоков), `NexusCapacitorBlockEntity` (кластерное хранение до 64 блоков × 500k FE).
- **Потребители:** `BaseCoreBlockEntity` (апкип щита, климат, крио, радар, ворота), `EnergyFloorPlateBlockEntity` (беспроводная зарядка инвентаря союзников).

### 2.4. Клиентский рендер и UI
- **GeckoLib 4:** большинство сложных блоков, 3 предмета и `NexusDroneEntity` используют `GeoModel` + `MultiPartGeoLayer` с разделением костей и LOD (`RenderLodHelper`).
- **Рендер купола:** `BaseCoreRenderer.onRenderLevelStage` рендерит сферу в `AFTER_TRANSLUCENT_BLOCKS` (с вырезом под открытые/закрытые ворота через subdivision 2×2).
- **RTS-камера:** `RtsCameraMixin` + `RtsBuilderCameraHandler` управляют положением камеры на клиенте при активном `rtsActive`.

## 3. Архитектурные проблемы (зафиксировано аудитом)
- Нарушена изоляция клиентского кода в `RtsBuilderToolItem`, `NexusPackets`, `BaseNexusMod`, `CreateCompat`, `CreateKineticInputRenderer`.
- Дублирование регистрации клиентских расширений предметов в `BaseNexusMod` и `CreateCompat`.
- Передача больших чисел FE через `ContainerData` (16-bit `short`).
- Несогласованность ID действий между `HoloTacticalTableBlockEntity` и `BaseCoreBlockEntity`.
- Тяжёлые синхронные обходы (BFS каждый тик, `betweenClosed` на ~80 000 блоков, heightmap на каждый кадр в `RadarScreen`).
