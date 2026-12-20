# Дорожная карта развития (FEATURE_ROADMAP)

> **Примечание:** перечисленные этапы являются **предлагаемым планом** по итогам аудита. Выполнение любого этапа требует явного утверждения владельца проекта.

## Этап 0 — Защита проекта (текущий)
- [ ] Инициализация Git-репозитория и настройка `.gitignore` (после одобрения владельца).
- [ ] Фиксация исходного состояния проекта в первом коммите.

## Этап 1 — Стабильность, Dedicated Server и целостность данных
- [ ] Изоляция клиентских импортов (`RtsBuilderToolItem`, `NexusPackets`, `BaseNexusMod`, `CreateCompat`, `CreateKineticInputRenderer`).
- [ ] Исправление 16-bit усечения `ContainerData` для FE и щита.
- [ ] Исправление потери FE при загрузке NBT (`PowerPylonBlockEntity`, `NexusCapacitorBlockEntity`, `CreateKineticInputBlockEntity`).
- [ ] Исправление `ShieldGateBlockEntity.setRemoved()` (не разбирать ворота при выгрузке чанка; сохранять `gateDummies`).
- [ ] Добавление проверок прав доступа (`isOwnerOrAlly` + дистанция) для `SensorRadarBlock`, `HoloTacticalTableBlock` и `NexusPackets`.

## Этап 2 — Ресурсы, крафты и локализация
- [ ] Создание `blockstates/*.json` для 7 блоков (`energy_collector`, `nexus_capacitor`, `energy_floor_plate`, `energy_cable`, `sensor_radar`, `holo_tactical_table`, `power_pylon`).
- [ ] Добавление недостающих ключей в `ru_ru.json` и `en_us.json`.
- [ ] Добавление недостающих рецептов крафта и обновление тегов (`nexus_multiblock`, `non_breakable`, `carryon/entity_blacklist`).

## Этап 3 — Починка существующих механик и оптимизация
- [ ] Исправление ID действий в `HoloTacticalTableBlockEntity`.
- [ ] Исправление 7-битной маски модулей (`AUTO_DESTRUCT`), проверки `areModulesIncompatible`, поведения `AUTO_DESTRUCT` при `coreHp <= 0`, шага поиска сундуков/накопителей (`dx += 1`).
- [ ] Исправление детекта турелей `tacz_turrets` и фильтрации Spore/Hordes в `SensorRadarBlockEntity` / `RadarScreen`.
- [ ] Оптимизация BFS в кабелях/конденсаторах/коллекторах, исправление `cluster.get(0) == be`, оптимизация `RadarScreen` (кэш карты высот).

## Этап 4 — Дроны, RTS-строительство и нереализованные режимы (требует дизайн-утверждения)
- [ ] Подключение `NexusDroneEntity` вместо `EntityType.ALLAY` в `SensorRadarBlockEntity`.
- [ ] Проектирование и реализация цикла `DroneBuildQueue` + `RtsBuilderToolItem` + `Role.BUILDER`.
- [ ] Решение по режимам щита «Куб»/«Контур», стелс-режиму, мини-куполу и тирам T4–T5.
