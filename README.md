# MineAI Assistant (Forge 1.20.1)
In-game AI chat (Gemini / OpenAI / Claude). Open with RIGHT SHIFT (changeable in Controls).
First time: paste your API key, press OK, chat opens. "API" button changes provider/key/model later.

## Build (Windows)
1. Install JDK 17 and Gradle 8.1.1.
2. In this folder: `gradle build`
3. Jar: `build/libs/mineai-1.0.0.jar` -> put in `.minecraft/mods` (Forge 47.x).

## Build without installing anything
Upload this folder to a GitHub repo -> Actions tab -> "build" -> download artifact `mineai-jar`.

## Security
API key is saved in PLAIN TEXT in `config/mineai.properties`. Anyone with that file can use your key.
Never share the file. The key is never shown in chat/logs. "Context" toggle (default OFF) sends health, hunger,
dimension, position, biome, game mode and inventory summary to the AI provider.

## Limits
Advice only: the AI does not move items or execute commands.

## v1.1
- Inventory Manager screen ("Inv" button in chat): your inventory is shown on top, type e.g. "give me 64 apples" below.
- The chat AI can also give items, change max health / heal, and change walking speed (e.g. "make me 2x faster", "set my health to 40", "reset").
- Actions are validated (real item ids, limits) and executed as normal Minecraft commands, so cheats/op level 2 are required
  (singleplayer: create world with cheats ON or Open to LAN with cheats). Server permissions are never bypassed.
- Replace the old jar in mods with mineai-1.1.0.jar (delete the old one).

## v1.2 - TACZ Gun Smith ("Gun" button)
Needs Timeless and Classics Zero (TACZ) on Forge 1.20.1. Tell the AI e.g. "build me a very strong sniper".
The mod reads your installed gun packs (`.minecraft/tacz`, `config/tacz/custom`, TACZ jar), the AI picks the best gun
+ compatible attachments (validated against the pack's allow-lists), shows a 3D preview (drag with the mouse to rotate),
and "Take" puts the gun and ammo in your inventory (cheats/creative required).
Base gun stats (damage etc.) are defined by the gun pack and are not changed; the AI builds the best loadout.
