# Region snapshot

The tick state of a region in a binary format SlopStone reads and writes: what it contains, when capture refuses a
region, how a result is loaded back, and the encoding. `SnapshotCapture` reads it from Paper, `SnapshotLoader` puts it
back, `Snapshot` encodes and decodes it.

## Snapshot contents

A snapshot captures a region's complete tick state at a tick boundary (after the network phase, before the next
`tickTime`). It holds everything needed to continue the region; what is left out is listed under "Omitted". Job
results use the same format.

Conventions:

- **The region box is the whole world.** Nothing in a region leaves it; positions outside read as air.
- **Order is preserved.** Lists filtered from world-wide Paper structures keep their relative order.
- **Absolute timestamps.** All times use the snapshot's `game_time` or `server_tick` clock and are shifted on load.
- **RNG is not transferred.** The service seeds its randomness from `game_time`.
- **Fixed behaviour.** The whole region ticks and TNT explodes. What plugins change about the region travels as
  [rules](#rules).

### Header and options

| Field                          | Paper source                      |
|--------------------------------|-----------------------------------|
| `min`, `size`                  | region area                       |
| `game_time`                    | `ServerLevel.getGameTime()`       |
| `server_tick`                  | `MinecraftServer.currentTick`     |
| `sub_tick_count`               | `Level.subTickCount`              |
| `next_entity_id`               | `ServerLevel.ENTITY_COUNTER + 1`  |
| `do_tile_drops`                | game rule `block_drops`           |
| `water_source_conversion`      | game rule `water_source_conversion` |
| `lava_source_conversion`       | game rule `lava_source_conversion` |
| `max_chained_neighbor_updates` | server property                   |

Server configuration the simulation follows:

| Field                           | Paper source                                                            |
|---------------------------------|-------------------------------------------------------------------------|
| `allow_headless_pistons`        | `paper-global.yml` `unsupported-settings.allow-headless-pistons`        |
| `optimize_explosions`           | `paper-world` `environment.optimize-explosions`                         |
| `item_merge_radius`             | `spigot.yml` `merge-radius.item`                                        |
| `only_merge_items_horizontally` | `paper-world` `entities.behavior.only-merge-items-horizontally`         |
| `max_tnt_per_tick`              | `spigot.yml` `max-tnt-per-tick`                                         |

Time of day, for the blocks that depend on it:

| Field               | Paper source                          |
|---------------------|---------------------------------------|
| `day_time`          | `ServerLevel.getDefaultClockTime()`   |
| `daylight_cycle`    | game rule `advance_time`              |
| `natural_dimension` | `!dimensionType().hasFixedTime()`     |

### Rules

What plugins change about the region, filled by the caller of `SnapshotCapture.capture`:

- `protected_boxes`: inclusive block boxes. Explosions (TNT, wind charges) do not break blocks inside them; entities
  are still pushed and damaged.
- `item_spawns`: if false, items that would spawn in the region (block drops, explosion drops) are not created.
  Items already in the snapshot stay.

`Rules.NONE` protects nothing and allows item spawns.

### Blocks

A palette of block state strings (e.g. `minecraft:repeater[delay=2,facing=north,locked=false,powered=true]`) and one
palette index per position, x fastest, then z, then y. Fluids are part of the block state.
Moving pistons and falling blocks also index into this palette.

### Block entities

Ticking block entities (moving pistons, hoppers, furnaces, brewing stands, jukeboxes, crafters, sculk) appear in
`Level.blockEntityTickers` order; non-ticking ones may appear in any order. Each entry must match the block at its
position. Other block entities (signs, banners, creaking hearts, etc.) are omitted.

- **Moving piston** (`PistonMovingBlockEntity`): `movedState`, `direction`, `extending`, `isSourcePiston`, `progress`,
  `progressO`, `lastTicked` (`deathTicks` is client-only). Read directly from fields, not NBT (`saveAdditional` writes
  `progressO` as progress).
- **Comparator** (`ComparatorBlockEntity`): `output`.
- **Container** (chest, trapped chest, barrel, shulker box, hopper, dispenser, dropper): all slots, plus
  `cooldownTime` and `tickedGameTime` for hoppers (`-1` and `0` for other containers).
- **Lectern** (`LecternBlockEntity`): `book`, `page`.
- **Furnace** (furnace, blast furnace, smoker): all slots, `cookingTimer` (as `cooking_time_spent`),
  `cookingTotalTime`, `litTimeRemaining`, `litTotalTime`, `recipesUsed` (recipe id and count).
- **Brewing stand**: all slots, `brewTime`, `fuel`. The ingredient of a running brew is slot 3, as on load from NBT.
- **Jukebox**: the record and, while a song plays, `ticksSinceSongStarted`.
- **Decorated pot**: the item inside. Sherds are not transferred.
- **Chiseled bookshelf**: all slots, `lastInteractedSlot`.
- **Crafter**: all slots, `craftingTicksRemaining`, the disabled slots, `triggered`.
- **Command block**: `successCount`, `powered`, `auto`, `conditionMet`. The command is not transferred.
- **Sculk** (sculk sensor, calibrated sculk sensor, sculk shrieker): `lastVibrationFrequency` and Paper's
  `rangeOverride` (sensors), `warningLevel` (shriekers), and the `VibrationSystem.Data`: the vibration in flight
  (`currentVibration`), `travelTimeInTicks`, and the selector's candidate with the game time it was added at.
  A vibration's source is the entity `getEntity` resolves at capture: a player, another entity by id with
  `dampensVibrations()`, or none. The projectile owner is not transferred.

### Scheduled ticks

`block_ticks` and `fluid_ticks` from the region's chunks (`LevelTicks.allContainers`), filtered to the region: `pos`,
`type`, `triggerTick`, `priority`, `subTickOrder`. List order does not matter; overdue ticks
(`triggerTick < game_time`) are sent as-is.

### Block events and torch burnout

- `ServerLevel.blockEvents`, filtered to the region in queue order: `pos`, `block`, `paramA`, `paramB`.
- `Level.redstoneUpdateInfos`, filtered to the region in deque order: `pos`, `when`.

### Entities

Simulated types (item, falling block, primed TNT, small fireball, arrow, spectral arrow, snowball, egg, wind charge)
are sent in `ServerLevel.entityTickList` order. Players and visual entities (displays, markers, interactions) are
omitted and left untouched on load. So are arrows that are critical, piercing, or have no physics: the service
simulates arrows as dispensers shoot them.

Projectiles (small fireballs, arrows, snowballs, eggs, wind charges) carry `hasBeenShot`. Arrows carry `inGround`, `inGroundTime`, `life`, `shakeTime`, `lastState`, `pickup` and the pickup item (which holds
the potion of a tipped arrow). Their owner and weapon are not transferred. Snowballs and eggs carry their item, wind
charges `accelerationPower` and `noDeflectTicks`.

### Item frames

Item frames (and glow item frames) in the region are sent so the service sees what comparators read and what
explosions hit: position, facing, item, rotation, `fixed`. They are context only; the loader leaves the server's item
frames alone.

Field names in [Encoding](#encoding) match Paper, except: `water_height`/`lava_height` (`getFluidHeight`
for `FluidTags.WATER`/`LAVA`), `preserve_motion` (always true, 26.3 has no such field), `axis_independent`
(`axisDependentOriginalMovement` is present), `supporting_block` (`mainSupportingBlockPos`), `old_pos` (`xo`, `yo`, `zo`), `delta`
(`getDeltaMovement()`), and `movements` (`movementThisTick`).

Section order (Moonrise `ChunkEntitySlices`) is not transferred; both sides insert entities in tick order, so every
section ends up in tick order.

### Omitted (derived or transient)

- **Idle or empty at a tick boundary:** the neighbor updater, `pendingBlockEntityTickers`, `toRunThisTick`,
  `blockEventsToReschedule`.
- **Derived or runtime-only:** caches, hopper `facing` (from block state), random state (see "RNG is not
  transferred").

## Refusals

Capture refuses a region if:

- the world's redstone implementation is not Eigencraft,
- the region contains an unsupported entity (anything other than simulated types, players, visual entities and item
  frames),
- the region contains primed TNT with `isIncendiary` set, or
- the region contains a daylight detector (ticks a block entity the service does not simulate).

The service fails jobs whose snapshot it cannot parse (unknown block states, items, or components). Behaviour it
runs but cannot reproduce exactly is reported with the result (PROTOCOL.md, "Unsupported behaviour").

## Loading a result

The loader validates the result, then replaces the region on the main thread between ticks:

1. Clear simulated state in the region: simulated entities, scheduled block and fluid ticks, block events, torch
   burnout entries, and transferred block entities except decorated pots and command blocks (players, item frames
   and visual entities stay).
2. Set changed blocks without side effects (`UPDATE_CLIENTS | UPDATE_SKIP_ALL_SIDEEFFECTS`; no updates, `onPlace`, or
   drops).
3. Create block entities in snapshot order so their tickers append to `blockEntityTickers` in that order. Decorated
   pots and command blocks are updated in place, so they keep their sherds and command; where the server has none,
   a new one is created.
4. Shift absolute timestamps: `trigger_tick`, torch `when`, `last_ticked`, `ticked_game_time`,
   `piston_deltas_game_time` and the sculk selector tick by `now - result.game_time`; `activated_tick` and `activated_immunity_tick` by
   `currentTick - result.server_tick`.
5. Rebase `sub_tick_order`: sort loaded ticks by their snapshot `sub_tick_order` and assign sequential values from
   Paper's `subTickCount` (advancing it).
6. Schedule the ticks, and append block events and torch toggles in order.
7. Add entities in order with fresh Paper IDs and their snapshot fields. Loading is not a spawn: the entities are
   added without spawn reason, so no `EntitySpawnEvent`, `ItemSpawnEvent` or `ProjectileLaunchEvent` fires (their
   spawn reason reads `CUSTOM`).

A vibration whose source is a loaded entity refers to that entity; other sources (players, entities no longer in the
result) load as none.

Rules, server configuration, time of day and item frames are not written back.

## Encoding

Big-endian, matching `java.io.DataOutputStream`:

| Type                       | Format                                               |
|----------------------------|------------------------------------------------------|
| `u8`, `i8`                 | 1 byte                                               |
| `bool`                     | `u8`, 0 or 1                                         |
| `u16`, `u32`, `i32`, `i64` | 2, 4, 4, 8 bytes                                     |
| `f32`, `f64`               | IEEE 754 (`writeFloat`, `writeDouble`), 4 or 8 bytes |
| `str`                      | `i32` byte length, UTF-8 bytes (not `writeUTF`)      |
| `pos`                      | `i32 x, i32 y, i32 z`                                |
| `vec3`                     | `f64 x, f64 y, f64 z`                                |
| `uuid`                     | 16 bytes (MSB `i64`, LSB `i64`)                      |
| `list<T>`                  | `i32 n`, then `n` items of `T`                       |
| `direction`                | `u8` (`DOWN, UP, NORTH, SOUTH, WEST, EAST` = 0..5)   |
| `priority`                 | `i8` (`TickPriority.getValue()`, -3..3)              |
| `state`                    | `i32` palette index                                  |

### Snapshot

```
u32   magic 0x54525750 ("TRWP")
u16   version 2
pos   min
i32   size_x, size_y, size_z
i64   game_time
i32   server_tick
i64   sub_tick_count
i32   next_entity_id
bool  do_tile_drops
bool  water_source_conversion
bool  lava_source_conversion
i32   max_chained_neighbor_updates
bool  allow_headless_pistons
bool  optimize_explosions
f64   item_merge_radius
bool  only_merge_items_horizontally
i32   max_tnt_per_tick
bool  item_spawns
list<Box>            protected_boxes Box = pos min, pos max (inclusive)
i64   day_time
bool  daylight_cycle
bool  natural_dimension
list<str>            palette
list<Run>            blocks          Run = state, i32 length (sum = size_x * size_y * size_z)
list<BlockEntity>    block_entities
list<Tick>           block_ticks     type is a block id ("minecraft:repeater")
list<Tick>           fluid_ticks     type is a fluid id ("minecraft:flowing_water")
list<BlockEvent>     block_events
list<TorchToggle>    torch_toggles
list<Entity>         entities
list<ItemFrame>      item_frames     ItemFrame = pos, direction, Item item, u8 rotation, bool fixed
```

```
BlockEntity = u8 kind, pos, then:
  0 moving piston: state moved_state, direction, bool extending, bool is_source_piston,
                   f32 progress, f32 progress_o, i64 last_ticked
  1 comparator:    i32 output
  2 container:     list<Item> slots (container size), i32 cooldown_time, i64 ticked_game_time
  3 lectern:       Item book, i32 page
  4 furnace:       list<Item> slots, i32 cooking_time_spent, i32 cooking_total_time,
                   i32 lit_time_remaining, i32 lit_total_time,
                   list<RecipeUse> recipes_used    RecipeUse = str recipe id, i32 count
  5 brewing stand: list<Item> slots, i32 brew_time, i32 fuel
  6 jukebox:       Item record, bool playing, i64 ticks_since_song_started (if playing)
  7 decorated pot: Item item
  8 chiseled bookshelf: list<Item> slots, i32 last_interacted_slot
  9 crafter:       list<Item> slots, i32 crafting_ticks_remaining, list<i32> disabled_slots, bool triggered
  10 command block: i32 success_count, bool powered, bool auto, bool condition_met
  11 sculk:        i32 last_vibration_frequency, bool has_range_override, i32 range_override (if true),
                   i32 warning_level, bool has_current, Vibration current (if true), i32 travel_time,
                   bool has_selector, Vibration candidate, i64 tick (if true)

Vibration   = str game event ("minecraft:note_block_play"), f32 distance, vec3 pos,
              u8 source (0 none, 1 entity, 2 player), i32 entity id, bool dampens_vibrations (if 1)

Item        = str id ("" if empty), i32 count, str components
              components: JSON-encoded DataComponentPatch via DataComponentPatch.CODEC and
              RegistryOps<JsonElement> ("" if empty)
Tick        = pos, str type, i64 trigger_tick, priority, i64 sub_tick_order
BlockEvent  = pos, str block, i32 a, i32 b
TorchToggle = pos, i64 when

Entity = u8 type (0 item, 1 falling block, 2 primed TNT, 3 small fireball, 4 arrow, 5 spectral arrow,
              6 snowball, 7 egg, 8 wind charge), i32 id,
         vec3 pos, vec3 old_pos, vec3 delta,
         f64 bb_min_x, bb_min_y, bb_min_z, bb_max_x, bb_max_y, bb_max_z,
         f64 fall_distance, f64 water_height, f64 lava_height,
         i32 tick_count, i32 remaining_fire_ticks,
         u8 flags: bit 0 on_ground, 1 horizontal_collision, 2 vertical_collision, 3 vertical_collision_below,
                   4 on_ground_no_blocks, 5 no_physics, 6 first_tick, 7 was_touching_water
         bool is_temporarily_active, bool preserve_motion,
         bool has_supporting_block, pos supporting_block (if true),
         i64 activated_tick, i64 activated_immunity_tick,
         list<Movement> movements,       Movement = vec3 from, vec3 to, bool axis_independent
         vec3 stuck_speed_multiplier, vec3 piston_deltas, i64 piston_deltas_game_time,
         then by type:
  0 item:           Item stack, i32 age, i32 pickup_delay, i32 health, i32 despawn_rate
  1 falling block:  state state, i32 time, bool drop_item, bool cancel_drop, bool hurt_entities,
                    f32 fall_damage_per_distance, i32 fall_damage_max, pos start_pos
  2 primed TNT:     i32 fuse, f32 explosion_power
  3 small fireball: f64 acceleration_power
  4, 5 arrow:       bool in_ground, i32 in_ground_time, i32 life, i32 shake_time,
                    i32 last_state (palette index, -1 if none), u8 pickup (0 disallowed, 1 allowed,
                    2 creative only), Item pickup_item
  6, 7 snowball, egg: Item item
  8 wind charge:    f64 acceleration_power, i32 no_deflect_ticks
  then for types 3-8: bool has_been_shot
```

In a result, entities with `id >= next_entity_id` (from the submitted header) were created by the service.
