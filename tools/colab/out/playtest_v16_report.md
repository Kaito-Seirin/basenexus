# BaseNexus V16.1 Playtest Analysis Report (Colab T4)

> **Verified Cross-Check Notes (added after local `latest.log` + source check):**
> - **P0 — `err_mycelium_cable` intercom spam:** `EnergyCableBlockEntity.java:414` triggers `SelfDestructSequence.broadcastVoice(..., "basenexus.sd.voice.err_mycelium_cable")` with no cooldown / prologue suppression whenever `westBreach` mycelium touches cables in `PrologueStructurePlacer.java:322,708`.
> - **P0 — ALL 10 player animations failing (`0/10`):** `playeranimator@2.0.4+1.21.1` threw `12x NPE` on reload (`AnimationJson.deserialize:81`, `GeckoLibSerializer.deserialize:58`) and `4x NPE` in `NexusPlayerAnimController.resolveAnimation:320` on `PrologueCinematicsClient:83,98`.
> - **P0 — Server stall during prologue:** `latest.log:4892` — `Can't keep up! Running 31308ms or 626 ticks behind`.
> - **P1 — Double `Seed-Zero` open message:** `latest.log:5307` (`16:46:27`) & `5322` (`16:46:43`).
> - **Note on Qwen3B false positives:** Pixel telemetry across all 64 frames measured `0%` frames with `>0.15%` magenta (`#FF00FF`) missing texture, so Qwen3B's `"purple-black checkerboard"` notes at `00:48`/`06:18` should be visually checked in `key_moments_sheet.jpg` / `f2_moments_sheet.jpg`.

- **Video:** `2026-12-27 16-41-56.mp4` (385.8s, 64 frames @ 6s)
- **Models:** `openai/whisper-small` + `Qwen/Qwen2.5-VL-3B-Instruct` (single-frame fp16)
- **Dark frames:** `[]`
- **Magenta missing-tex frames (>0.15%):** `[]`
- **Static/frozen runs:** `[['01:36', '01:48', 4]]`

## 1. Frame-by-Frame VLM Inspection

### 00:06
The image shows the world creation menu from a modded version of Minecraft with options for "Type of World," "World Seed Key," and toggles for "Building Generation" and "Bonus Chest." The interface is partially obscured by an overlay showing part of a redstone circuit structure.

UI elements include:
- Menu tabs: "Game," "World," "Other"
- Buttons: "Create New World," "Cancel"

Blocks present on-screen appear

### 00:48
The image is from the game Minecraft and shows an underground room with redstone walls and green stone floor tiles. The player's inventory contains one block of cobblestone. There is no NPC present, but there appears to be a purple-black checkerboard pattern on some surfaces, indicating potential graphical issues.

### 01:54
The player has activated an emergency cryo protocol and achieved the "Cryo" achievement. The screen shows a blue sky with clouds through a mesh-like filter, indicating a glitch where the sky is not rendered properly.

### 02:00
- The player is inside the "Complex" with an NPC named Kaito_Seirin who has achieved the achievement "[Суровое]" ("Tough").
- The room contains two large machines labeled as reactors or servers, one of which has a "+" symbol indicating it's active.
- A small window shows coordinates: 158, 52, -125.
- The player's health bar indicates full health at the bottom right corner.
- There are no concrete defects observed in the image; everything appears to

### 02:18
• The player is inside the Nexus base with a cryo-pod labeled "Base Nexus" to their right.
• A notification at the bottom of the screen indicates an electrical network failure due to fungal mycelium blocking power cables; it advises deactivating the line and cleaning the Thermoregulator.
• The player's inventory shows various items including a purple block that appears to be a modded item or resource.
• An NPC stands near the cryo-pod, appearing idle but not armed.
• There are no concrete defects such as

### 02:30
The image is from the game "Minecraft" and shows an interior space with shelves containing various items such as boxes and containers. The player has achieved new recipes and completed challenges like "Archivist Nexus." There's also a chat window displaying messages from other players. The interface includes health bars for characters named Kaito_Seirin and Solor-Bayias. The screen displays FPS stats at the top left corner.

### 02:48
- The image is from the game "Minecraft" version 1.21.1 with mods installed, including "BaseNexus."
- The player's inventory contains various items such as armor sets, tools, and resources like coal and iron ingots.
- A crafting interface is open, showing different stages of creating an item or character model.
- The player has selected a red-themed armor set for creation.
- There is no indication of concrete clipping or other visual issues; everything appears to be rendered correctly within the game environment.

The image

### 03:12
- The player is inside a room with green flooring and walls made of glass-like material. There is a door with a glowing blue panel behind it.
- A notification at the bottom left corner reads: "Сбой сети: грибной мицелий перекрыл силовой кабель. Обесточьте линию и очистите Терморезонан."
- The player's health bar shows full hearts, indicating they have no damage or health issues currently.
- In the top right corner, there

### 03:30
The image is from the game "Minecraft," showing a player's perspective inside a base named Nexus. The screen displays various HUD elements such as health bars, an item bar with purple and gold items, and a chat message indicating someone saying something about hot rings tasting better than cold ones. There is also a map on the top right corner of the screen.

### 03:48
The image is from the game "Minecraft," showing an underground room with wooden floors and walls. The player has obtained a container and needs to transport it to the Eastern exit of the excavation area.

UI elements include:
- Health bar at the bottom left corner.
- Inventory slots containing various items.
- A mini-map on the top right corner displaying coordinates: -173, 52, -144.
- An alert message

### 03:54
- The player is inside a room with brick walls and wooden floors. There is an NPC labeled "Железный Блок" at the top right corner of the screen.
- A message box reads: "[КОМПЛЕКС] Сбой сети: грибной мицелий перекрыл силовой кабель. Обесточьте линию и очистите Терморезонан."
- The player's inventory contains various items including a red block, a purple item, and some

### 04:00
The screenshot shows a Minecraft game with the player inside a glass structure on a rainy night. The screen displays various HUD elements such as health bars and an inventory bar at the bottom. There is also a map in the top right corner showing coordinates (-187, -66, -144) and a message indicating that Seed-Zero is a sleeping module of Base Aura T0. The environment outside the structure appears to be underwater with

### 04:18
• The image is from the game "Minecraft" version 1.21.1 using the BaseNexus modpack.

• The player's inventory shows items such as a pickaxe, an axe, and some blocks of different materials like stone and iron.

• A message in Russian reads: "[КОМПЛЕКС] Минус девяносто секунд. Давление хладагента критическое. Если вы всё ещё читаете этот протокол... поздравляю, вы

### 04:24
The image is from the game "Minecraft," showing an underwater base with a malfunctioning machine labeled as "[COMPLEX]". The player's health bar shows they have full hearts and some experience points. There is also a map on the top right corner of the screen displaying coordinates: X=188, Y=70, Z=-141.

### 04:30
- The game is set to "Выживание" mode with the player's health at full capacity.
- A new achievement titled "Инициатива Нексус" has been unlocked.
- The player holds an item that appears to be a "Зернотермический реактор".
- There is no concrete defect or clipping issue present in the image.

### 04:42
The image is from the game "Minecraft," showing a player's perspective of a lush green landscape with water bodies and trees. The player has a health bar at the bottom left corner filled with red hearts, indicating they have taken damage. There is an NPC named "Проторазум" speaking to the player about a signal being lost and warning them not to move until further notice. The screen also displays various game elements such as inventory slots containing

### 05:00
- The screenshot is from the game "Minecraft" version 1.21.1 with mods installed, specifically using the "BaseNexus" mod pack.
- The player's inventory contains various items including armor pieces, tools, and weapons.
- A crafting interface is open showing different stages of creating an item or character model.
- The player has selected a red hooded outfit for creation.
- There are no concrete defects such as clipping, empty GUIs, or other visual issues present in the image.

The screenshot appears to be taken

### 05:06
The image is from the game "Minecraft," showing a complex setup with redstone circuits and machinery on a platform surrounded by walls. The player's inventory includes various tools like an axe and a pickaxe.

UI elements include:
- A minimap in the top right corner.
- Health bar at the bottom left.
- Inventory slots displaying different items including a purple block and a pickaxe.
- A message box indicating a network issue: "С

### 05:12
• The base is named "Base Nexus" with various structures including a reactor core, storage tanks, and power cables.
• A notification at the bottom of the screen states: "Сбой сети: грибной мицелий перекрыл силовой кабель. Обесточьте линию и очистите Терморезонаном." which translates to "Network failure: Fungal mycelium has blocked the power cable. Power off the line and clean it using Thermal Resonator."
•

### 05:18
• The player is inside a complex with various structures including a reactor core and a large room filled with machinery.

• A message at the bottom of the screen reads: "Сбой сети: грибной мицелий перекрыл силовой кабель. Обесточьте линию и очистите Терморезаком." which translates to "Network failure: Fungal mycelium has blocked the power cable. Power off the line and clean it with the Thermoregulator."

• The player

### 05:36
The image is from the game Minecraft and shows an underground area with stone walls and a blue honeycomb patterned door. The player's inventory includes various tools such as a pickaxe, shovel, and block of obsidian. There is also a chat message indicating that there was a network issue due to a mushroom colony blocking power cables. The screen displays performance metrics like FPS and CPU usage at the top left corner.

UI: Chat window displaying error message

### 05:48
- The screenshot is from the game Minecraft version 1.21.1 with the mod "BaseNexus" installed. It shows an inventory interface open to the "Строительные блоки" (Building Blocks) tab.

- In the player's hand, there appears to be a small object that looks like a tool or weapon, but it is not fully visible due to its size relative to other items in the inventory.

- There are no NPCs present in the image; only various building materials and tools can be seen in the

### 06:00
- The screenshot is from the game Minecraft version 1.21.1 with mods installed, specifically showing the "Base Nexus" mod interface.
- The player's inventory contains various items including armor pieces, tools, and weapons like a pistol labeled as "Block 17."
- A dialogue box titled "Block 17" provides information about an item named "Патроны 9×19мм," which translates to "9x19mm ammunition." It mentions that it has 0% jam chance at level

### 06:18
The image shows the main menu of a Minecraft game with options such as "Return to Game," "Achievements," and "Statistics." The player's skin is labeled "Skin Deep" at the bottom right corner.

Rendering defect: There appears to be a purple-black checkerboard pattern on some parts of the screen.

## 2. Audio Transcript (Whisper-small)
- Audio stats: RMS=`0.2638`, Peak=`1.0000`
- `[126.64 -> 148.7]` ლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლ වවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවවව� you ლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლლ
- `[148.7 -> 150.7]` Polyometric signature confirmed.
- `[150.7 -> 152.7]` Proceed to the vault chamber ahead.
- `[152.7 -> 158.7]` I have a final present prepared for you before perimeter failure. You
- `[169.26 -> 226.6]` My I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on here, but I don't know what's going on 
- `[226.6 -> 229.6]` de-energize line before thermal purge.
- `[242.6 -> 286.0]` That is C-Zero, a dormant base core T-Zero unit. Sc scrap it to your back and move, do not drop it inside the complex. T-minus 90 seconds, coolant pressure terminal. If you are still reading this manifest, congratulations on outrunning your department head, climb. Biological danger, mycelium intrusion inside power, cable insulation, current leak detected, de-energize line before thermal purge. 10-9 run, little lantern, signal lost, wait. No, I can still hear your core humming above the ash.
- `[289.0 -> 346.0]` Danger perimeter turrets unpowered. Defense-energize line before thermal purge. Biological danger, mycelium intrusion inside power, cable insulation, current leak detected, de-energize line before thermal purge.
- `[346.0 -> 351.0]` Biological danger. Mycelium intrusion inside power. Cable insulation.
- `[351.0 -> 379.76]` Currently detected. The energized line before thermal purge. Thank you.

## 3. Filtered Log Summary
# Log Summary (3062 filtered lines)

## Mod mentions in filtered log
- spore: 464
- playeranimator: 137
- hordes: 128
- tacz: 92
- basenexus: 46
- xaero: 44
- easy_npc: 43
- atlas: 5
- puberty: 4
- swakozas: 3

## Top ERROR / FATAL / Exception buckets
- [x16] 1725: [27Dec2026 16:41:00.225] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/butane.json' missing model for variant: 'createdefensive:butane#
- [x12] 1761: [27Dec2026 16:41:00.229] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/ethane.json' missing model for variant: 'createdefensive:ethane#
- [x12] 1804: [27Dec2026 16:41:00.233] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/creosote.json' missing model for variant: 'createdefensive:creos
- [x12] 2961: java.lang.NullPointerException: Cannot invoke "com.google.gson.JsonElement.toString()" because the return value of "com.google.gson.JsonObject.get(String)" is null
- [x12] 3004: java.lang.NullPointerException: Cannot invoke "com.google.gson.JsonElement.getAsJsonObject()" because the return value of "com.google.gson.JsonObject.get(String)" is null
- [x11] 1939: [27Dec2026 16:41:00.251] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/formaldehyde.json' missing model for variant: 'createdefensive:f
- [x11] 1978: [27Dec2026 16:41:00.255] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/carbon_monoxide.json' missing model for variant: 'createdefensiv
- [x11] 1989: [27Dec2026 16:41:00.256] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/ethylene.json' missing model for variant: 'createdefensive:ethyl
- [x11] 2166: [27Dec2026 16:41:00.278] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_gold.json' missing model for variant: 'createdefensive:mo
- [x11] 2217: [27Dec2026 16:41:00.285] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_pig_iron.json' missing model for variant: 'createdefensiv
- [x11] 2342: [27Dec2026 16:41:00.299] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_bismuth.json' missing model for variant: 'createdefensive
- [x11] 2438: [27Dec2026 16:41:00.310] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_rose_gold.json' missing model for variant: 'createdefensi
- [x11] 2519: [27Dec2026 16:41:00.319] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_invar.json' missing model for variant: 'createdefensive:m
- [x11] 2540: [27Dec2026 16:41:00.321] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_staballoy.json' missing model for variant: 'createdefensi
- [x11] 2551: [27Dec2026 16:41:00.322] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_zinc.json' missing model for variant: 'createdefensive:mo
- [x11] 2562: [27Dec2026 16:41:00.323] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_zinc.json' missing model for variant: 'createdefensive:mo
- [x10] 1617: [27Dec2026 16:41:00.210] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/raw_crude_oil.json' missing model for variant: 'createdefensive:
- [x10] 1662: [27Dec2026 16:41:00.217] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/gasoline.json' missing model for variant: 'createdefensive:gasol
- [x10] 1683: [27Dec2026 16:41:00.220] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/kerosene.json' missing model for variant: 'createdefensive:keros
- [x10] 1773: [27Dec2026 16:41:00.230] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/methane.json' missing model for variant: 'createdefensive:methan
- [x10] 1783: [27Dec2026 16:41:00.231] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/methane.json' missing model for variant: 'createdefensive:methan
- [x10] 1794: [27Dec2026 16:41:00.232] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/creosote.json' missing model for variant: 'createdefensive:creos
- [x10] 1928: [27Dec2026 16:41:00.250] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/nitric_dioxide.json' missing model for variant: 'createdefensive
- [x10] 1950: [27Dec2026 16:41:00.252] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/formaldehyde.json' missing model for variant: 'createdefensive:f
- [x10] 2095: [27Dec2026 16:41:00.270] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_salt.json' missing model for variant: 'createdefensive:mo
- [x10] 2114: [27Dec2026 16:41:00.272] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/irradiated_water.json' missing model for variant: 'createdefensi
- [x10] 2124: [27Dec2026 16:41:00.273] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/irradiated_water.json' missing model for variant: 'createdefensi
- [x10] 2151: [27Dec2026 16:41:00.276] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_iron.json' missing model for variant: 'createdefensive:mo
- [x10] 2228: [27Dec2026 16:41:00.286] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_aluminum.json' missing model for variant: 'createdefensiv
- [x10] 2293: [27Dec2026 16:41:00.294] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_tin.json' missing model for variant: 'createdefensive:mol
- [x10] 2303: [27Dec2026 16:41:00.295] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_tin.json' missing model for variant: 'createdefensive:mol
- [x10] 2313: [27Dec2026 16:41:00.296] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_nickel.json' missing model for variant: 'createdefensive:
- [x10] 2331: [27Dec2026 16:41:00.298] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_uranium.json' missing model for variant: 'createdefensive
- [x10] 2353: [27Dec2026 16:41:00.300] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_bismuth.json' missing model for variant: 'createdefensive
- [x10] 2394: [27Dec2026 16:41:00.305] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_weapons_grade_uranium.json' missing model for variant: 'c
- [x10] 2418: [27Dec2026 16:41:00.308] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_depleted_uranium.json' missing model for variant: 'create
- [x10] 2428: [27Dec2026 16:41:00.309] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_steel.json' missing model for variant: 'createdefensive:m
- [x10] 2458: [27Dec2026 16:41:00.312] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_violet_gold.json' missing model for variant: 'createdefen
- [x10] 2469: [27Dec2026 16:41:00.313] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_electrum.json' missing model for variant: 'createdefensiv
- [x10] 2509: [27Dec2026 16:41:00.318] [Worker-ResourceReload-10/WARN] [net.minecraft.client.resources.model.BlockStateModelLoader/]: Exception loading blockstate definition: 'createdefensive:blockstates/molten_gunsteel.json' missing model for variant: 'createdefensiv

## Top Resource / Missing Asset issues
- [x1] 903: [27Dec2026 16:40:37.972] [modloading-sync-worker/ERROR] [net.zerocontact.ZeroContactLogger/]: Failed to load item data:
- [x1] 1141: [27Dec2026 16:40:38.860] [modloading-sync-worker/ERROR] [net.zerocontact.ZeroContactLogger/]: Failed to load recipe data:
- [x1] 1314: [27Dec2026 16:40:45.834] [Render thread/INFO] [tacz/GunPackFinder]: Found 3 possible gunpack(s) and added them to resource set.
- [x1] 1332: [27Dec2026 16:40:52.791] [Render thread/INFO] [org.berezka.berezka_api.resources.CustomPackSupplier/]: [Berezka API] openPrimary with info: Pack
- [x1] 1333: [27Dec2026 16:40:52.796] [Render thread/INFO] [net.minecraft.server.packs.resources.ReloadableResourceManager/]: Reloading ResourceManager: tacz
- [x1] 1335: [27Dec2026 16:40:53.006] [Worker-ResourceReload-1/ERROR] [net.minecraft.Util/]: Invalid path in pack: sporewithin:sounds/NEURAL_CREDITS.txt, ign
- [x1] 1336: [27Dec2026 16:40:53.050] [Worker-ResourceReload-10/INFO] [xaero.lib.XaeroLib/]: Loading XaeroLib common 1/2!
- [x1] 1338: [27Dec2026 16:40:53.134] [Worker-ResourceReload-1/ERROR] [net.minecraft.Util/]: Invalid path in pack: daffas_arsenal:tacz_sounds/mg3/daffas_mg3_
- [x1] 1340: [27Dec2026 16:40:53.207] [Worker-ResourceReload-8/INFO] [com.sporewithin.SporeWithin/]: SporeWithin loaded successfully.
- [x1] 1372: [27Dec2026 16:40:53.665] [Worker-ResourceReload-3/WARN] [GeckoLib/]: Unsupported geometry json version: 1.21.0 for model tacz_turrets:geo/entity
- [x1] 1380: [27Dec2026 16:40:53.891] [Worker-ResourceReload-1/WARN] [net.minecraft.client.sounds.SoundManager/]: File spore:sounds/bairn_ambient1.ogg does n
- [x1] 1386: [27Dec2026 16:40:54.078] [Worker-ResourceReload-5/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Invalid frame index on sprite s
- [x1] 1387: [27Dec2026 16:40:54.080] [Worker-ResourceReload-5/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Invalid frame index on sprite s
- [x1] 1389: com.google.gson.JsonSyntaxException: com.google.gson.stream.MalformedJsonException: Unterminated object at line 7 column 3 path $.
- [x1] 1397: Caused by: com.google.gson.stream.MalformedJsonException: Unterminated object at line 7 column 3 path $.
- [x1] 1422: [27Dec2026 16:40:54.620] [Worker-ResourceReload-4/ERROR] [GeckoLib/]: Unable to parse animation: melee_3
- [x1] 1425: [27Dec2026 16:40:54.620] [Worker-ResourceReload-4/INFO] [net.minecraft.server.LoggedPrintStream/]: [STDERR]: Geckolib.CompoundException: Unable 
- [x1] 1456: [27Dec2026 16:40:54.925] [Worker-ResourceReload-5/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Invalid frame index on sprite s
- [x1] 1457: [27Dec2026 16:40:54.926] [Worker-ResourceReload-5/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Invalid frame index on sprite s
- [x1] 1458: [27Dec2026 16:40:54.962] [Worker-ResourceReload-5/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Invalid frame index on sprite s
- [x1] 1473: [27Dec2026 16:40:55.405] [Worker-ResourceReload-5/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Unused frames in sprite spore:i
- [x1] 1487: [27Dec2026 16:40:55.729] [Worker-ResourceReload-10/ERROR] [net.minecraft.client.resources.model.ModelManager/]: Failed to load model tfmg:models
- [x1] 1515: [27Dec2026 16:40:55.857] [Worker-ResourceReload-4/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Unused frames in sprite spore:i
- [x1] 1516: [27Dec2026 16:40:55.929] [Worker-ResourceReload-4/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Invalid frame index on sprite s
- [x1] 1517: [27Dec2026 16:40:55.929] [Worker-ResourceReload-4/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Invalid frame index on sprite s
- [x1] 1518: [27Dec2026 16:40:56.143] [Worker-ResourceReload-5/ERROR] [net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader/]: Using missing text
- [x1] 1523: 	at TRANSFORMER/minecraft@1.21.1/net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader.lambda$create$0(SpriteResourceLoader.java:38) 
- [x1] 1524: 	at TRANSFORMER/minecraft@1.21.1/net.minecraft.client.renderer.texture.atlas.SpriteResourceLoader.loadSprite(SpriteResourceLoader.java:66) ~[cli
- [x1] 1534: [27Dec2026 16:40:56.367] [Worker-ResourceReload-4/INFO] [BaseNexus/]: [BaseNexus] Hooked playeranimator 2.x layer basenexus:nexus_player_anim (B
- [x1] 1543: [27Dec2026 16:40:57.300] [Worker-ResourceReload-9/INFO] [xaero.lib.XaeroLib/]: Loading XaeroLib client 1/2!
- [x1] 1544: [27Dec2026 16:40:57.335] [Worker-ResourceReload-5/WARN] [net.minecraft.client.renderer.texture.SpriteContents/]: Invalid frame index on sprite s
- [x1] 1546: [27Dec2026 16:40:57.367] [Worker-ResourceReload-4/INFO] [com.taczfpm.compat.TaCZFirstpersonModelcompatibility/]: HELLO FROM CLIENT SETUP
- [x1] 1547: [27Dec2026 16:40:57.368] [Worker-ResourceReload-4/INFO] [com.taczfpm.compat.TaCZFirstpersonModelcompatibility/]: MINECRAFT NAME >> Kaito_Seirin
- [x1] 1553: [27Dec2026 16:40:57.534] [Worker-ResourceReload-6/INFO] [xaero.minimap.XaeroMinimap/]: Loading Xaero's Minimap - Stage 1/2
- [x1] 1554: [27Dec2026 16:40:57.669] [Worker-ResourceReload-10/INFO] [com.sporewithin.SporeWithin/]: SporeWithin Client Setup complete.
- [x1] 1556: [27Dec2026 16:40:59.321] [Worker-ResourceReload-9/WARN] [xaero.lib.XaeroLib/]: io exception while checking patreon: Online mod data expired! Dat
- [x1] 1558: [27Dec2026 16:40:59.912] [Render thread/INFO] [Easy NPC: Core/]: [Texture Registration Helper] Registered texture TextureModelKey{uuid=c3ed6254-
- [x1] 1559: [27Dec2026 16:40:59.930] [Render thread/INFO] [Easy NPC: Core/]: [Texture Registration Helper] Registered texture TextureModelKey{uuid=dd9e7b53-
- [x1] 1560: [27Dec2026 16:40:59.943] [Render thread/INFO] [Easy NPC: Core/]: [Texture Registration Helper] Registered texture TextureModelKey{uuid=3b5e083d-
- [x1] 1561: [27Dec2026 16:40:59.959] [Render thread/INFO] [Easy NPC: Core/]: [Texture Registration Helper] Registered texture TextureModelKey{uuid=eb88a682-

## BaseNexus-specific log lines (total 46, showing key/unique)
31: [27Dec2026 16:39:42.917] [main/INFO] [net.neoforged.fml.loading.moddiscovery.ModDiscoverer/SCAN]: Found mod file "basenexus-1.0.0-alpha.1.jar" [locator: {mods folder locator at C:\Users\drago\AppData\Roaming\FreesmLauncher\instances\1.21.1\minecraft\mods},
226: 		Base Nexus 1.0.0-alpha.1 (basenexus)
538: [27Dec2026 16:40:23.298] [modloading-worker-0/INFO] [BaseNexus/]: BaseNexus: TaCZ EntityHurtByGunEvent.Pre hook registered.
539: [27Dec2026 16:40:23.353] [modloading-worker-0/INFO] [BaseNexus/]: BaseNexus: TaCZ com.tacz.guns.api.event.server.AmmoHitBlockEvent hook registered.
540: [27Dec2026 16:40:23.392] [modloading-worker-0/INFO] [BaseNexus/]: BaseNexus: The Hordes net.smileycorp.hordes.common.event.HordeFindSpawnPosEvent hook registered.
541: [27Dec2026 16:40:23.448] [modloading-worker-0/INFO] [BaseNexus/]: Base Nexus integrations -> GeckoLib=true, Create=true, CreateAddition=true, TaCZ=true, CBC=true, CreateDefensive=true, Spore=true, Hordes=true, EnhancedAI=true, DefenseTurrets=true, ColdSwe
542: [27Dec2026 16:40:23.456] [modloading-worker-0/INFO] [BaseNexus/]: PubertyModCompat -> swakozas_puberty_mod/puberty=true, customBodyShapeMod=true
1333: [27Dec2026 16:40:52.796] [Render thread/INFO] [net.minecraft.server.packs.resources.ReloadableResourceManager/]: Reloading ResourceManager: tacz_resources, vanilla, mod_resources, mod/sodium, mod/easy_npc, mod/fabric_renderer_api_v1, mod/sodium_extra, mo
1534: [27Dec2026 16:40:56.367] [Worker-ResourceReload-4/INFO] [BaseNexus/]: [BaseNexus] Hooked playeranimator 2.x layer basenexus:nexus_player_anim (Bendable Cuboids JSON ready).
2755: [27Dec2026 16:41:08.608] [Worker-ResourceReload-4/INFO] [snownee.jade.Jade/]: Start loading plugin from com.basenexus.compat.jade.BaseNexusJadePlugin
3920: [27Dec2026 16:41:16.582] [Render thread/INFO] [BaseNexus/]: [BaseNexus] Loaded 19 subtitle cues (cps=14.5, gap=2000ms).
4317: [27Dec2026 16:42:44.381] [Worker-Main-4/INFO] [net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement/]: [Berezka Mixins] getCustomRotation mixin for Optional[basenexus:breached_bio_bunker] new rotation: null, default rotation: NONE
4906: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.resolveAnimation(NexusPlayerAnimController.java:320) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4907: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playForPlayer(NexusPlayerAnimController.java:233) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4908: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playLocal(NexusPlayerAnimController.java:202) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4909: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playLocal(NexusPlayerAnimController.java:196) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4910: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.PrologueCinematicsClient.handleEffect(PrologueCinematicsClient.java:83) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4911: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.BaseNexusClient.lambda$onClientSetup$18(BaseNexusClient.java:104) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4912: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.network.NexusPackets.lambda$handlePrologueEffect$71(NexusPackets.java:1431) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4914: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.network.NexusPackets.handlePrologueEffect(NexusPackets.java:1431) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4960: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.resolveAnimation(NexusPlayerAnimController.java:320) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4961: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playForPlayer(NexusPlayerAnimController.java:233) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4962: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playLocal(NexusPlayerAnimController.java:202) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4963: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playLocal(NexusPlayerAnimController.java:196) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4964: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.PrologueCinematicsClient.handleEffect(PrologueCinematicsClient.java:83) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4965: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.BaseNexusClient.lambda$onClientSetup$18(BaseNexusClient.java:104) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4966: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.network.NexusPackets.lambda$handlePrologueEffect$71(NexusPackets.java:1431) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
4968: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.network.NexusPackets.handlePrologueEffect(NexusPackets.java:1431) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5088: [27Dec2026 16:44:25.179] [Server thread/INFO] [BaseNexus/]: TaczNpcShooterBridge: TaCZ IGunOperator reflection bridge initialized.
5126: [27Dec2026 16:44:41.797] [Worker-Main-7/INFO] [net.minecraft.world.level.levelgen.structure.pools.JigsawPlacement/]: [Berezka Mixins] getCustomRotation mixin for Optional[basenexus:overgrown_kinetic_substation] new rotation: null, default rotation: CLOCK
5188: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.resolveAnimation(NexusPlayerAnimController.java:320) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5189: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playForPlayer(NexusPlayerAnimController.java:233) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5190: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playLocal(NexusPlayerAnimController.java:202) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5191: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playLocal(NexusPlayerAnimController.java:196) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5192: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.PrologueCinematicsClient.handleEffect(PrologueCinematicsClient.java:98) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5193: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.BaseNexusClient.lambda$onClientSetup$18(BaseNexusClient.java:104) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5194: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.network.NexusPackets.lambda$handlePrologueEffect$71(NexusPackets.java:1431) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5196: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.network.NexusPackets.handlePrologueEffect(NexusPackets.java:1431) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5242: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.resolveAnimation(NexusPlayerAnimController.java:320) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5243: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playForPlayer(NexusPlayerAnimController.java:233) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5244: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playLocal(NexusPlayerAnimController.java:202) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5245: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.anim.NexusPlayerAnimController.playLocal(NexusPlayerAnimController.java:196) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5246: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.PrologueCinematicsClient.handleEffect(PrologueCinematicsClient.java:98) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5247: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.client.BaseNexusClient.lambda$onClientSetup$18(BaseNexusClient.java:104) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5248: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.network.NexusPackets.lambda$handlePrologueEffect$71(NexusPackets.java:1431) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]
5250: 	at TRANSFORMER/basenexus@1.0.0-alpha.1/com.basenexus.network.NexusPackets.handlePrologueEffect(NexusPackets.java:1431) ~[basenexus-1.0.0-alpha.1.jar%23314!/:?]