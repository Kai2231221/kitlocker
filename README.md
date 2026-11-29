# Kit Locker (Fabric, Minecraft 1.21.11)

Press **K** to open a minimal, cinematic kit screen with 50 slots (10 pages of 5; mouse wheel or the arrows switch pages).

- **STORE** saves your whole inventory (hotbar, main, armor, offhand) into that slot.
- **LOAD** applies the kit.
  - Creative: spawns the kit exactly.
  - Survival: never creates items. It rearranges what you already carry into the kit's layout
    (exact enchants first, then same item), and tells you how many items were missing.
- **x** clears a slot (click twice to confirm).
- Click a kit to open it: see the whole kit laid out like an inventory, **rename** it, overwrite it,
  **copy code** to share it (and **paste kit** on the main screen to import one), duplicate or delete it.

Kits are saved on your PC in `.minecraft/config/kitlocker/kits.json`, so they survive restarts
and work on every server that has the mod.

Install the mod on the **server and the client** (it is needed on both for LOAD to work).
Requires Fabric Loader 0.18.1+ and Fabric API. The key can be changed in Controls > Kit Locker.

## Build (pick one)

**A. GitHub (no setup):** create a GitHub repo, upload this whole folder, open the Actions tab,
run "build". Download the `kitlocker` artifact: the jar is inside.

**B. Locally:** install JDK 21 and Gradle 9.2+, then in this folder run `gradle build`.
The jar appears in `build/libs/` (use `kitlocker-1.1.0.jar`, not the `-sources` one).
Or open the folder in IntelliJ IDEA and run the `build` Gradle task.

If Gradle says `yarn_mappings` does not exist, open gradle.properties and set it to the latest
1.21.11 build listed at https://fabricmc.net/develop.
