# Kit Locker 2.0 (Fabric, Minecraft 1.21.11)

Press **K** for a minimal, cinematic kit screen: 50 kits over 10 pages (mouse wheel turns pages).

**List view**
- Click a kit to open it. **STORE** saves your whole inventory into that slot, **LOAD** applies it, **x** deletes it.
- **PASTE** imports a kit code from your clipboard into the first free slot.
- **IMPORT** loads every `.json` / `.txt` file in `.minecraft/config/kitlocker/import/` into free slots
  (done files move to `import/done/`). Accepts Kit Locker kits.json files, single kits, and share codes.

**Kit view** (the whole kit laid out like an inventory, hover a slot to see the item)
- Rename the kit at the top, it saves automatically.
- **LOAD** the full kit, **HOTBAR** only, or **ARMOR** only.
- **OVERWRITE**, **COPY CODE** (share a kit as text), **DUPLICATE**, **DELETE** (overwrite/delete ask twice).
- **MOVE UP / MOVE DOWN** reorder your kits.

**UNDO** (list header): every load first saves your current inventory; UNDO puts it back (press again to toggle).

**Loading rules**
- Creative: the kit is spawned exactly.
- Otherwise: it never creates items. It rearranges what you already carry into the kit's layout and tells
  you how many items were missing.

**Quick-load key:** Controls > Kit Locker > "Quick-load last kit" (unbound by default) loads the last kit
you loaded without opening the screen.

Kits are saved on your PC in `.minecraft/config/kitlocker/kits.json` (with a `.bak` of the previous save).
Install the mod on the **server and the client**; LOAD needs it on both. Requires Fabric Loader 0.18.1+ and Fabric API.

## Build

**GitHub (no setup):** upload this folder to a repo, open Actions > build > Run workflow, download the
`kitlocker` artifact and use `kitlocker-2.0.0.jar` (not the `-sources` one).

**Locally:** JDK 21 + Gradle 9.2+, then `gradle build`; the jar is in `build/libs/`.
