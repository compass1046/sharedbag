# SharedBag

> A server-side NeoForge 1.21.1 mod that makes **one inventory shared by every player** in a world — main inventory, armor, offhand, ender chest and the selected hotbar slot. Works across all dimensions, persisted with the world, and gated behind a master switch that is **off by default**.

[中文说明](README.md) · [Changelog](CHANGELOG.md) · [MIT License](LICENSE)

---

## What it does

Every player sees and edits the same 36 main slots, 4 armor slots, 1 offhand slot, 27 ender chest slots, and the same hotbar selection index. Switching dimensions does not switch inventories. Remove the mod (or turn it off) and everything behaves exactly like vanilla again.

| Feature | Behavior |
| --- | --- |
| Main inventory (36) | Shared by all players |
| Armor (4) | Shared |
| Offhand (1) | Shared |
| Ender chest (27) | Shared |
| Hotbar selection | Synchronized (selecting slot 3 selects it for everyone) |
| Dimensions | One inventory everywhere |
| Death | Drops everything like vanilla by default (configurable) |
| Persistence | Stored in `<world>/data/sharedbag_inventory.dat` |
| Master switch | Off by default; `config/sharedbag.properties` or `/compass on\|off` |
| Fake players | Ignored (automation mods are not pulled into the shared inventory) |

## Requirements

Minecraft 1.21.1 · NeoForge 21.1.x (built against 21.1.268) · Java 21+

The client does not have to install it: all logic runs server side and slot contents are synced by vanilla container packets. NeoForge stopped checking client/server mod lists in 1.20.2, and this mod registers no network channels of its own, so clients without the mod can still join (there is no `displayTest` switch to set — that key no longer exists in the 1.21.1 loader). For single-player, install it on the client so the integrated server loads it.

## Install

1. Drop the jar into `mods`.
2. Start the game/server once — `config/sharedbag.properties` is created.
3. Set `enabled=true` (or run `/compass on` in game).
4. **Leave the world and join again** (or restart the server) for it to take effect.

Back up the world before enabling it for the first time.

## Configuration

`config/sharedbag.properties`

| Key | Default | Meaning |
| --- | --- | --- |
| `enabled` | `false` | Master switch. Off = the mod does nothing at all |
| `protect_on_death` | `false` | `false`: death drops the whole shared inventory like vanilla. `true`: nothing is dropped |

Changes apply after rejoining the world; there is no runtime hot switch (mid-session toggling would leave some players on the shared list and some not, because `ServerPlayer` rebuilds its `Inventory` on respawn/dimension change).

## Commands

Permission level 2 (cheats or OP).

| Command | Effect |
| --- | --- |
| `/compass` (`/compass status`) | Show switch state, sync state and data file info |
| `/compass on` / `/compass off` | Write the config to on/off (applies on next world join) |

## How it works

Only Mixin, server side, no custom packets:

- `Inventory.<init>` — replace `items` / `armor` / `offhand` with the shared lists, rebuild `compartments`, copy the shared selected slot.
- `Inventory.load` — cancelled while sharing, so player NBT cannot overwrite the shared inventory.
- `Inventory.save` — returns an empty list while sharing, so the shared inventory is not written into each player's NBT.
- `Inventory.dropAll` — cancelled when `protect_on_death=true`.
- `Player.<init>` — replace `enderChestInventory` with the shared container.
- `PlayerEnderChestContainer.fromTag` / `createTag` — ignore / empty the per-player ender chest NBT while sharing.
- `PlayerEnderChestContainer.stillValid` — always true (two players opening different ender chests would otherwise close each other's screen).

Slot synchronization is vanilla: `AbstractContainerMenu.broadcastChanges()` every tick, and `ClientboundSetCarriedItemPacket` for the selection.

## Caveats

1. Death is shared: one player's death drops the shared inventory (including armor/offhand) unless `protect_on_death=true`.
2. `inventoryTick` runs once per online player for the shared slots — vanilla items are unaffected, but some modded items may tick faster.
3. Ender chests never auto-close due to distance.
4. No team/dimension isolation: literally everyone shares one inventory.
5. Turning the switch off and on again does not merge inventories acquired in between.
6. Do not let several players use "sort inventory" features at the same time.
7. 1.21.1 + NeoForge 21.1.x only.

## Build from source

There is **no Gradle project**; `build.ps1` calls `javac` / `jar` directly and needs no downloads. You need JDK 21+ and an installed Minecraft 1.21.1 + NeoForge 21.1.x (its `libraries` folder is used as the classpath).

```powershell
.\build.ps1
.\build.ps1 -McRoot 'D:\Minecraft\.minecraft' -JavaHome 'C:\Program Files\Java\jdk-21' `
            -NeoForgeVersion 21.1.268 -Profile 'NeoForge 1.21.1'
```

Output: `build\libs\sharedbag-1.21.1-<version>.jar`.

The script reads the exact library versions from the launcher profile `versions\<id>\<id>.json`, so a `.minecraft` folder with many installed versions cannot pull in the wrong jar.

## License

[MIT](LICENSE). Back up your world first.