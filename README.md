# MoonScript Documentation (Minecraft 1.12.2 · CleanroomMC · LuaJIT)

**MoonScript** is a sandboxed Lua scripting runtime powered by **LuaJIT** (`party.iroiro.luajava 4.2.0`) for Minecraft 1.12.2 (CleanroomMC / Forge). It includes `runConfig.json` pack configuration, transactional hot-reload, live HEI/JEI synchronization (crafting & smelting), custom item/block registration, ore generation (`worldgen`), a built-in named resource pack, and an **Embedded TCP LSP Server** (`socat`).

---

## 1. Folder Structure & `runConfig.json`

On first launch, MoonScript automatically generates its workspace under `<gameDir>/moonscript/`:

```text
moonscript/
├── runConfig.json  # Pack name, packId, author, version, debug flag, and loaders
├── pack.mcmeta     # Auto-generated resource pack metadata (pack_format: 3)
├── preInit/        # Custom item & block registration (requires restart)
├── init/           # Initialization scripts (non-reloadable)
├── postInit/       # Recipes, furnace, oredict, items, events, worldgen (hot-reload)
├── client/         # Custom tooltips & client-side logic (reloaded by /ms reload)
├── lib/            # Shared helper modules for require()
└── assets/
    └── <packId>/   # Matches packId in runConfig.json (multi-namespace supported)
        ├── blockstates/
        ├── lang/
        ├── models/
        │   ├── block/
        │   └── item/
        └── textures/
            ├── blocks/
            └── items/
```

### Example `moonscript/runConfig.json`

```json
{
  "packName": "Deep Stone",
  "packId": "deepstone",
  "author": "YourName",
  "version": "1.0.0",
  "debug": false,
  "loaders": {
    "preInit": ["preInit/"],
    "init": ["init/"],
    "postInit": ["postInit/"],
    "client": ["client/"]
  }
}
```

* `packName` — Display name of the built-in resource pack (`MoonScriptResourcePack` & `pack.mcmeta`).
* `packId` — Default namespace for `content.item(...)`, `content.block(...)`, and `assets/<packId>/`.
* `loaders` — Folders loaded for each lifecycle phase (`preInit`, `init`, `postInit`, `client`).
* `debug` — Debug flag accessible in Lua via `PACK.debug`.

| Folder | Forge Phase | Hot-Reload (`/ms reload`) | Primary Use |
| :--- | :--- | :--- | :--- |
| `preInit/` | `FMLPreInitializationEvent` | No | `content.item`, `content.block` |
| `init/` | `FMLInitializationEvent` | No | Setup logic before `postInit` |
| `postInit/` | `FMLPostInitializationEvent` | Yes (full) | `recipes`, `furnace`, `oredict`, `items`, `events`, `worldgen` |
| `client/` | Client `postInit` | Yes (via `/ms reload`) | `tooltips` & client logic |
| `lib/` | Lazy via `require()` | Reloads with VM | Shared functions/constants |

---

## 2. In-Game Commands

Short alias: **`/ms`** (permission level `2` / OP).

* `/ms reload` — Reloads `postInit/` and `client/`, reverts previous actions via `ReloadTracker`, applies new actions, and syncs crafting/smelting changes to HEI/JEI.
* `/ms status` — Displays active action counts for `preInit`, `init`, `postInit`, and `client`.
* `/ms lsp start [port]` — Starts the embedded TCP LSP server on `127.0.0.1` (default port `25575`).
* `/ms lsp stop` — Stops the embedded LSP server.
* `/ms lsp status` — Shows LSP server status and active port.
* `/ms help` — Prints command usage.

---

## 3. Built-in Globals & Sandbox Security

For safety, dangerous libraries (`io`, `os`, `package`, `debug`, `ffi`, `java`, `dofile`, `loadfile`) are **disabled**. Available standard libraries: `base`, `table`, `string`, `math`, and `bit`.

### `log`

Writes to `logs/moonscript.log` (and mirrors to the Minecraft console when `logToConsole = true` in `config/moonscript.cfg`).

```lua
log.info("Information message")
log.warn("Warning message")
log.error("Error message")
```

### Global Constants

* `MOON_PHASE` — Active phase name (`"preInit"`, `"init"`, `"postInit"`, `"client"`).
* `PACK` — Metadata table from `runConfig.json` (`PACK.name`, `PACK.id`, `PACK.author`, `PACK.version`, `PACK.debug`).
* `mods` — Namespace table for third-party mod compatibility modules.

### `require(specifier)`

Only loads `.lua` files inside the `moonscript/` directory (protected against path traversal such as `../../`).

* **Standard:** `require("math_helper")` → `moonscript/lib/math_helper.lua` or `moonscript/math_helper.lua`.
* **Luau-style (if enabled):** `require("./helper")`, `require("../shared")`, `require("@lib/utils")`, and `init.lua`.

---

## 4. Item & Ingredient Format (`ItemParser`)

| Format | Example | Description |
| :--- | :--- | :--- |
| `modid:item` | `"minecraft:diamond"` | Metadata `0`, count `1` |
| `modid:item:meta` | `"minecraft:wool:14"` | Specific metadata (red wool) |
| `modid:item:*` | `"minecraft:wool:*"` | Wildcard metadata (inputs/filters only) |
| `modid:item*count` | `"minecraft:string*4"` | Stack count (recipe outputs) |
| `modid:item:meta*count` | `"minecraft:dye:15*3"` | Metadata + count |
| `ore:oreName` | `"ore:stickWood"` | OreDictionary entry (crafting ingredients) |

---

## 5. Custom Item & Block Registration (`content`)

Available only in **`moonscript/preInit/`**. Changes require a **game restart**. Omitting the namespace prefix defaults to `PACK.id` from `runConfig.json`.

### `content.item(id, [options])`

| Option | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `stackSize` | `number` | `64` | Max stack size (`1..64`) |
| `tab` | `string` | `"misc"` | `buildingBlocks`, `decorations`, `redstone`, `transportation`, `food`, `tools`, `combat`, `brewing`, `materials`, `misc` |
| `rarity` | `string` | `"common"` | `common`, `uncommon`, `rare`, `epic` |
| `glow` | `boolean` | `false` | Enchantment glint effect |
| `tooltip` | `string` | `nil` | Built-in tooltip line |

```lua
content.item("steel_ingot", {
    stackSize = 64,
    tab = "materials",
    rarity = "uncommon",
    glow = false,
    tooltip = "Crafted for " .. PACK.name,
})
```

### `content.block(id, [options])`

| Option | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `material` | `string` | `"rock"` | `rock`, `iron`/`metal`, `wood`, `dirt`/`ground`, `sand`, `glass`, `cloth`/`wool` |
| `hardness` | `number` | `2.0` | Block hardness |
| `resistance` | `number` | `10.0` | Blast resistance |
| `harvestTool` | `string` | `"pickaxe"` | Effective tool (`"pickaxe"`, `"axe"`, `"shovel"`, etc.) |
| `harvestLevel` | `number` | `0` | Harvest tier (`0` wood, `1` stone, `2` iron, `3` diamond) |
| `light` | `number` | `0.0` | Light level (`0.0`–`1.0`) |
| `tab` | `string` | `"buildingBlocks"` | Creative tab |

```lua
content.block("steel_block", {
    material = "iron",
    hardness = 5.0,
    resistance = 12.0,
    harvestTool = "pickaxe",
    harvestLevel = 2,
    light = 0.0,
    tab = "buildingBlocks",
})
```

---

## 6. Crafting Recipes (`recipes`)

Fully hot-reloadable in **`moonscript/postInit/`** with live **`minecraft.crafting`** sync in HEI/JEI `4.36.1`.

* `recipes.remove(recipeId)` — Replaces the recipe with a `DummyRecipe` (prevents `RecipeBook` / vanilla advancement crashes). Removing the call and running `/ms reload` automatically restores the original recipe.
* `recipes.addShaped(id, outputSpec, patternTable, keyTable)` — Adds a `ShapedOreRecipe`.
* `recipes.addShapeless(id, outputSpec, ingredientsTable)` — Adds a `ShapelessOreRecipe`.
* `recipes.addSmelting(inputSpec, outputSpec, [xp])` — Adds a furnace smelting recipe.

```lua
recipes.remove("minecraft:iron_pickaxe")

recipes.addShaped("easy_pickaxe", "minecraft:iron_pickaxe*1", {
    "CC",
    "CC",
}, {
    C = "minecraft:coal",
})

recipes.addShapeless("wool_to_string", "minecraft:string*4", {
    "minecraft:wool:*",
})
```

---

## 7. Furnace (`furnace`)

Fully hot-reloadable in **`moonscript/postInit/`** with live **`minecraft.smelting`** sync in HEI/JEI `4.36.1`.

* `furnace.add(inputSpec, outputSpec, [xp])`
* `furnace.removeByInput(inputSpec)`
* `furnace.removeByOutput(outputSpec)`
* `furnace.removeAll()`

```lua
furnace.removeByOutput("minecraft:iron_ingot")
furnace.add("minecraft:rotten_flesh", "minecraft:leather", 0.5)
```

---

## 8. OreDictionary (`oredict`)

Fully hot-reloadable in **`moonscript/postInit/`**.

* `oredict.add(oreName, itemSpec)`
* `oredict.remove(oreName, itemSpec)`
* `oredict.clear(oreName)`
* `oredict.getItems(oreName)` → `string[]`
* `oredict.getNames(itemSpec)` → `string[]`
* `oredict.exists(oreName)` → `boolean`

```lua
oredict.add("ingotSteel", PACK.id .. ":steel_ingot")
log.info("Items in ingotSteel: " .. #oredict.getItems("ingotSteel"))
```

---

## 9. Items (`items`)

* `items.exists(itemSpec)` → `boolean`
* `items.getName(itemSpec)` → `string`
* `items.getMaxStackSize(itemSpec)` → `number`
* `items.setMaxStackSize(itemSpec, size)` (`1..64`, reverted on reload)
* `items.getAll([modid])` → `string[]`

```lua
if items.exists("minecraft:ender_pearl") then
    items.setMaxStackSize("minecraft:ender_pearl", 64)
end
log.info("Total vanilla items: " .. #items.getAll("minecraft"))
```

---

## 10. World Generation (`worldgen`)

Hot-reloadable in **`moonscript/postInit/`** (applies to newly generated chunks).

### `worldgen.addOre(id, blockSpec, [options])`

| Option | Type | Default | Description |
| :--- | :--- | :--- | :--- |
| `minY` | `number` | `0` | Minimum height (`0..255`) |
| `maxY` | `number` | `64` | Maximum height (`0..255`) |
| `size` | `number` | `8` | Vein size |
| `chances` | `number` | `8` | Spawn attempts per chunk |
| `dimensions` | `number[]` | `{ 0 }` | Dimension IDs (`0` Overworld, `-1` Nether, `1` End) |
| `replace` | `string` | `"minecraft:stone"` | Target block to replace |

```lua
worldgen.addOre("steel_vein", PACK.id .. ":steel_block", {
    minY = 12,
    maxY = 64,
    size = 8,
    chances = 10,
    dimensions = { 0 },
    replace = "minecraft:stone",
})
```

---

## 11. Event Listeners (`events`)

Old listeners are automatically unregistered on `/ms reload`.

### `events.on(eventName, function(ctx) ... end)`

| Event | `ctx` Properties | Cancelable? |
| :--- | :--- | :--- |
| `"block_break"` | `ctx.player`, `ctx.block` (`id`, `x`, `y`, `z`), `ctx.cancel()` | Yes |
| `"right_click_block"` | `ctx.player`, `ctx.block`, `ctx.item`, `ctx.cancel()` | Yes |
| `"player_join"` | `ctx.player` | No |
| `"entity_death"` | `ctx.entity`, `ctx.damageType`, `ctx.player` (if player kill) | No |

`ctx.player` properties: `name`, `isSneaking`, `isCreative`, `sendMessage(text)`.

```lua
events.on("block_break", function(ctx)
    if ctx.block.id == "minecraft:diamond_ore" and not ctx.player.isSneaking then
        ctx.player.sendMessage("Hold Shift to mine diamond ore!")
        ctx.cancel()
    end
end)
```

---

## 12. Custom Tooltips (`tooltips`)

Runs in **`moonscript/client/`** and reloads automatically on `/ms reload`.

* `tooltips.add(itemSpec, text)` — Appends a tooltip line (supports `§` formatting codes).
* `tooltips.clear(itemSpec)` — Removes all tooltip lines except the item name.

```lua
tooltips.add(PACK.id .. ":steel_ingot", "§7Core material for " .. PACK.name)
```

---

## 13. Custom Assets & Named Resource Pack

The `moonscript/` folder is automatically mounted as a built-in resource pack using `packName` and `packId` from `runConfig.json`. You can also place multiple namespace folders under `moonscript/assets/`.

Example for `packId = "deepstone"`:

* `moonscript/assets/deepstone/models/item/steel_ingot.json`:

```json
{
  "parent": "item/generated",
  "textures": {
    "layer0": "deepstone:items/steel_ingot"
  }
}
```

* `moonscript/assets/deepstone/textures/items/steel_ingot.png` (16×16)
* `moonscript/assets/deepstone/lang/en_us.lang`:

```properties
item.deepstone.steel_ingot.name=Steel Ingot
tile.deepstone.steel_block.name=Steel Block
```

---

## 14. Embedded LSP Server (`socat`)

MoonScript includes a built-in JSON-RPC LSP server inside the Minecraft JVM with zero extra dependencies.

1. Start the server in-game:

   ```text
   /ms lsp start
   ```

   *(Defaults to `127.0.0.1:25575`, or pass a custom port with `/ms lsp start 25580`.)*

2. Connect any stdio LSP client (Zed, Neovim, VS Code, etc.) via `socat`:

   ```bash
   socat STDIO TCP:127.0.0.1:25575
   ```

   Or create a wrapper script at `~/.local/bin/moonscript-lsp` (`chmod +x`):

   ```bash
   #!/usr/bin/env bash
   exec socat STDIO TCP:127.0.0.1:25575
   ```

### Live Autocomplete & Hover

* **Outside strings:** all MoonScript APIs (`recipes`, `furnace`, `oredict`, `items`, `events`, `tooltips`, `content`, `worldgen`, `log`, `PACK`, `MOON_PHASE`, `mods`, `require`) with parameter signatures and **Markdown hover docs**.
* **Inside strings:**
  * `ore:` → `OreDictionary.getOreNames()`
  * `potion:` → `ForgeRegistries.POTIONS`
  * `biome:` → `ForgeRegistries.BIOMES`
  * `enchant:` → `ForgeRegistries.ENCHANTMENTS`
  * `entity:` → `ForgeRegistries.ENTITIES`
  * `fluid:` → `FluidRegistry`
  * `recipes.remove("...")` → `ForgeRegistries.RECIPES`
  * `worldgen.addOre(..., "...")` → `ForgeRegistries.BLOCKS`
  * `items.getAll("...")` → active mod IDs (`Loader.getActiveModList()`)
  * `events.on("...")` → MoonScript event names
  * General string context → `ForgeRegistries.ITEMS` & `ForgeRegistries.BLOCKS`

---

## 15. Configuration & Troubleshooting

Config file: **`config/moonscript.cfg`**

* `scriptTimeoutMillis` (`2500`) — Maximum wall-clock time per script file load.
* `strictMode` (`true`) — Aborts the entire phase reload on any error (preserving the previously active state).
* `logToConsole` (`true`) — Mirrors MoonScript logs to the main Minecraft console.

Full log: **`logs/moonscript.log`**.

* **Recipe changes do not appear:** Ensure the script is inside a `postInit/` loader folder from `runConfig.json`, save the file, and run `/ms reload`.
* **Custom items/blocks or pack name did not update:** Changes to `preInit/` or `runConfig.json` require a game restart.
* **Missing purple/black texture:** Confirm all JSON/PNG filenames are lowercase and placed under `moonscript/assets/<packId>/...` (matching your item/block namespace).
* **LSP not responding:** Verify `/ms lsp status` reports `Running` and that your `socat` port matches.
