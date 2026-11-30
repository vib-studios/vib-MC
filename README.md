# vib-MC

<div align="center">

[![Work in Progress](https://img.shields.io/badge/status-WIP-red?style=for-the-badge)]()
[![AI Generated](https://img.shields.io/badge/AI-Generated-9cf?style=for-the-badge)]()
[![Vibecoded](https://img.shields.io/badge/Vibecoded-ff69b4?style=for-the-badge)]()
[![Minecraft](https://img.shields.io/badge/Minecraft-1.8--26.3-blue?style=for-the-badge&logo=minecraft)]()
[![License: LGPL--3.0](https://img.shields.io/badge/License-LGPL--3.0-blue?style=for-the-badge)](LICENSE)
[![Version](https://img.shields.io/badge/version-0.8.0-blue?style=for-the-badge)](#version-history)
[![Rolling Release](https://img.shields.io/badge/release-rolling%20latest-blue?style=for-the-badge)](https://github.com/vib-studios/vib-MC/releases/latest)

**vibed into existence** — a Minecraft server made entirely by AI, one prompt at a time.

**Minecraft 1.8 → 26.3** — excluding 1.16, 1.16.1 and 1.19.3

</div>

---

`vib-MC` is a Minecraft Java Edition server implementation built from scratch through AI-assisted/vibecoded development — no vanilla code, no Bukkit fork, just prompts, one at a time. It started as an experiment in "can this even connect", and it is now a real, playable server: clients from **Minecraft 1.8 through 26.3** (excluding 1.16, 1.16.1 and 1.19.3) can join the same server, walk around persistent procedurally generated worlds, and — as of v0.8.0 — actually play survival.

The project focuses on experimenting with Minecraft server internals, custom world generation, persistence, multiplayer, plugins, and making the server easy to extend.

vib-MC is a hobby/experimental project and is not intended to replace mature server software such as Paper or Vanilla. Development is rapid and early: world and player-data formats may, while unlikely, change without migration, and resets could be required at any time.

## Releases

vib-MC ships as a **rolling release**. Every push to `main` rebuilds and republishes a single `latest` release, so the download link never changes. The current snapshot is **v0.8.0**; older `vX.Y.Z` tags are kept as history:

```text
https://github.com/vib-studios/vib-MC/releases/latest/download/vib-mc.jar
```

Grab `vib-mc.jar` from the [latest release](https://github.com/vib-studios/vib-MC/releases/latest). The `vX.Y.Z` tags further down are kept as history from before the switch.

## Current build — v0.8.0

**v0.8.0 is where vib-MC stops being a world you look at and becomes one you can play.** Blocks drop what you break, tools wear out, sand and gravel fall, water and lava flow, leaves decay, and ore generates in veins. You can starve, drown, suffocate, burn and fall — and heal again when you are fed. Crafting works in your inventory and at a crafting table, furnaces smelt, chests keep 27 slots across restarts, armour reduces damage, and PvP hits back with knockback. Players see each other on modern clients, and the death screen names the actual cause. Blocks, damage and deaths finally make sounds.

Mobs now share the world with you: zombies, skeletons, creepers, spiders, Endermen, blazes, ghasts, magma cubes, passive animals, and the Ender Dragon in the End. They chase, attack, take damage, drop visible items you can pick up, and are simulated server-side. vib-MC is not a Vanilla or Paper replacement, and not every Minecraft mechanic is implemented, but the survival loop is real.

### Multi-version support

vib-MC accepts Minecraft Java Edition clients from **1.8 through 26.3**, over PacketEvents-based multi-version networking on top of Netty. Configuration registries for 26.2 and 26.3 (including `sulfur_cube_archetype`, `block_transformer` and `decorated_pot_pattern`) are supplied by vendored ViaVersion NBT assets read through PacketEvents, so newer clients receive the registries they expect.

Explicitly **not** supported: **1.16**, **1.16.1** and **1.19.3** — those three are rejected at handshake (see [Protocol version model](#protocol-version-model) for why).

## Previous Release — v0.0.7

v0.0.7 - The survival release: block drops, falling physics, flowing fluids, hunger, crafting, smelting, chest storage, armour, PvP, mobs, item drops and sounds.

## Earlier Release — v0.0.6

v0.0.6 - Add PacketEvents-based protocol handling, player storage, world persistence and generation, structure resources, updated tests, and supporting development tools.

### World persistence

- Persistent `world/` directory
- Persistent `level.dat`
- Persistent world seed
- Persistent chunk storage under `world/region/`
- UUID-keyed player state under `playerdata/` (dimension, position, health, food, game mode, flight, selected slot, and complete inventory item NBT)
- Gzipped chunk data
- Chunks load from disk when already saved
- New chunks are generated only when they do not already exist
- Incremental saving — unchanged chunks are not rewritten
- `/save-all` saves changed chunks, mob/item entity data, and players, and reports what was written
- Automatic saving through `autosave-interval-ticks`
- Runtime `/save-on` and `/save-off` control automatic saves; `/save-all` forces a save, and shutdown still persists world and player data
- Corrupt/truncated chunk files are detected and regenerated
- Chunk writes use temporary files before replacement to reduce partial-write corruption

### Configuration

```properties
autosave-interval-ticks=6000
```

Set `autosave-interval-ticks=0` to disable automatic saving.

### New-world seeds

The default is now `seed=`. A blank seed chooses a random 64-bit seed once, writes it to the new world's `level.dat`, and restores that same seed on every restart. Existing `server.properties` files are never rewritten, and an existing saved world's seed always wins.

### Authentication and proxies

- `online-mode=true` uses the Minecraft 1.12.2 RSA/AES login handshake and Mojang session-server verification.
- Authenticated UUIDs and signed skin properties are forwarded to clients.
- `proxy-mode=legacy` accepts trusted BungeeCord forwarding and Velocity's 1.12.2-compatible **legacy** forwarding mode.
- Set `proxy-trusted-address` to the proxy's backend-facing address. Direct connections are rejected in proxy mode.
- Velocity modern forwarding cannot exist on protocol 340 because Login Plugin Request was added after Minecraft 1.12.2; configure Velocity with `player-info-forwarding-mode = "legacy"` for this server.

```properties
online-mode=true
proxy-mode=none
proxy-trusted-address=127.0.0.1
shutdown-message=Server closed
```

### World layout

```text
world/
├── level.dat            seed, time, weather, and world metadata
├── containers.dat       chest and furnace contents
└── region/
    └── r.<x>.<z>.chunk  gzipped chunk data
```

For an existing world, the seed stored in `level.dat` takes priority over the configured seed so an existing world cannot silently change its terrain generation seed.

## Features

| Status | Feature |
|:------:|---------|
| ✅ | Server startup |
| ✅ | Minecraft 1.8 – 26.3 client connections (except 1.16, 1.16.1, 1.19.3) |
| ✅ | Custom world generation |
| ✅ | Chunk generation and streaming |
| ✅ | Players appear in each other's tab list and world |
| ✅ | Player movement and disconnects synchronize between clients |
| ✅ | Direct online-mode authentication and legacy proxy forwarding |
| ✅ | Persistent Overworld, Nether, and End dimensions |
| ✅ | Detection-based Nether portal activation and dimension travel |
| ✅ | Lenient vanilla-style flight detection when `allow-flight=false` |
| ✅ | Server-stop and unsupported-version kick messages |
| ✅ | World persistence |
| ✅ | Chunk persistence |
| ✅ | Incremental world saving |
| ✅ | Plugin API |
| ✅ | Commands |
| ✅ | Multiplayer-oriented server architecture |
| 🚧 | More advanced terrain generation |
| ✅ | Per-column biome data sent to clients |
| ✅ | Data-driven structure templates with default oak trees |
| ✅ | Nether |
| ✅ | Block breaking, placement and block drops |
| ✅ | Block physics — falling sand/gravel, flowing water and lava, leaf decay |
| ✅ | Hunger, food and damage (fall, void, drowning, suffocation, fire, lava, cactus, starvation) |
| ✅ | Crafting, smelting and chest storage |
| ✅ | Native vanilla crafting/furnace windows with all quick mouse actions |
| ✅ | Armour and PvP combat |
| ✅ | Mobs — hostile, passive, ranged, explosive, and the Ender Dragon |

Crafting opens the vanilla 2x2 inventory grid and 3x3 workbench screen. The server does not synchronize the client recipe book across every supported version, so ingredients must be placed in the grid manually; once a result appears, all vanilla quick actions (shift-click, drag, drop, offhand swap and double-click collection) work.

## World Generation

vib-MC has its own procedural world generator rather than relying on Vanilla's terrain generator.

The generator is being expanded with features such as:

- Hills and varied terrain
- Sand and water
- Trees
- Ores
- Caves and cave entrances
- Different environments/biomes
- Generated structures

World generation uses a seed and remains deterministic for a given world seed. The Overworld interprets vendored vanilla 26.3 density functions, noise, and biome climate parameters; the Nether uses vanilla noise-driven biomes and dimension-specific surface blocks; the End keeps deterministic central islands. Existing saved chunks are preserved; only newly generated chunks use the newer generator.

## Vanilla-data structures and features

Generated objects come from Minecraft's own data, vendored under `src/main/resources/vanilla/data/minecraft/`. There is no custom `.vstruct`/`.vpool`/`.vstructure` format and no external `structures/` override path. `VanillaStructureCatalog` reads structure JSON, template pools, processor lists, and structure NBT; `VanillaStructureRegistry` applies structure-set placement and jigsaw assembly. `VanillaFeatureCatalog` and `VanillaFeatureRegistry` read configured/placed features and place trees, vegetation, ores, springs, fungi, and other feature types using their JSON configuration. Both systems honor biome and dimension filters and are disabled when `generate-structures=false`.

## Blocks, portals, and persistence

Player digging and placement now update authoritative chunks, broadcast block-change packets, invalidate the network cache, and persist through autosave or `/save-all`. Creative hotbar updates and basic survival stack consumption are supported. Nether portals are no longer generated: build a standard 4x5 obsidian frame and use flint and steel on it; the server detects the completed frame and fills its interior. End Portal Frames can be placed, filled one-by-one with Eyes of Ender, and activate a completed 12-frame ring.

## Mobs

Hostile and passive mobs are authoritative server-side entities, spawned naturally around players when `spawn-monsters` and `spawn-animals` are enabled in `server.properties`. They pursue targets, wander, melee or repeatedly fire projectiles, creepers visibly swell and hiss while their fuse burns, then blast a crater, knock nearby players back, and drop their loot, Endermen teleport cleanly to a new visual position after eye contact or damage and are hurt by rain or water, undead burn in daylight, sheep and cows graze grass down to dirt, and the Ender Dragon appears in the End. Passive animals ignore players who only walk past, flee only after being hit, and then calm down after a short panic. Mobs respect solid blocks with their full width and height (Endermen need three blocks of headroom, so two-block doors stop them), step up single-block obstacles, fall under gravity, swing when attacking, flash red when hurt, and glance around while idle; melee, projectiles, explosions, and Enderman eye contact all need a clear line of sight, Endermen only fight the player who actually provoked them, and provocation requires the player's crosshair to pass through the Enderman's eyes rather than merely pointing near it. Attacks are paced so they do not hit every tick. Mobs that nobody has near them despawn, while the Ender Dragon stays with its dimension. Ranged mobs kite rather than hugging the player, and skeletons are rendered holding a bow. Any destroyed block or mob death produces visible item drops that can be picked up by walking over them, whether or not a player caused it. Mobs and dropped items persist through autosave, `/save-all`, and restarts in each world's `entities.dat`. `/spawnmob <type> [player]` spawns a specific mob for testing or boss fights (for example `/spawnmob blaze` or `/spawnmob ender_dragon`). Their movement is deliberately simple — there is no full vanilla-style pathfinding yet.

## Operators

`/op <online-player>` and `/deop <online-player>` write UUID-based, vanilla-shaped `ops.json` entries. Operators bypass command permission checks. The server console can bootstrap the first operator.

## Protocol organization

Protocol 340 packet IDs, version metadata, brand channel, and wire constants are centralized in `Protocol340`, reducing version-specific literals in handlers and providing a clear seam for future protocol adapters. The server sends `MC|Brand` with `vib-MC` after login and includes per-column biome bytes in full chunk packets.

## Protocol version model

PacketEvents owns handshake version detection and connection-state transitions, and vib-MC configures it with the latest supported baseline (Minecraft 26.3) instead of a hardcoded 1.12.2 server version. That baseline only selects registry/PacketType defaults; because this custom endpoint accepts multiple wire versions directly, PacketEvents prepares each wrapper against the target `User#getClientVersion()` so packet IDs and version-dependent wrapper layouts match that connection. PacketEvents currently exposes this behavior behind its `ChannelInjector#isProxy()` capability even though vib-MC is not a forwarding proxy; no ViaVersion translation layer is installed. This does not invent semantic translations for concepts vib-MC has not implemented, but supported wrappers are encoded with the target protocol's IDs and layouts. Minecraft 1.16 and 1.16.1 are explicitly rejected because PacketEvents 2.13 reports incorrect clientbound packet IDs for those two releases. Minecraft 1.19.3 is also rejected because PE reads a profile-key field that the release no longer sends. Configuration and registry compatibility currently targets Minecraft 26.3 with PacketEvents 2.14.0; the required registry data is vendored from ViaVersion Mappings rather than requiring a ViaVersion runtime.

## PacketEvents-backed world data

World chunks store PacketEvents `WrappedBlockState` objects directly, and inventories use PacketEvents `ItemStack`/`ItemType` directly. Structure palettes, terrain generation, block interaction, creative inventory updates, durability, `/give`, persistence, and chunk packets all share those semantic objects instead of parallel vib-MC block/item IDs.

Player data and world containers share one versioned `InventoryCodec`. The server is authoritative: slots are copied on every read/write, stacks are clamped to their item's maximum, and an obsolete or damaged save file is discarded rather than partially migrated. Window sessions derive their menu ids and slot counts from the target client version, so crafting, furnace and chest screens open natively from 1.8 through 26.3 without a global server-version switch.

A `ServerPlayer` is created immediately for every PacketEvents `User`. Its world, UUID, username, and other not-yet-known login state remain nullable until authentication completes; `isInWorld()` distinguishes active gameplay players. Packet wrappers are created at call sites and sent directly with `User.sendPacket(...)`; there is no pending-connection class, packet facade, or parallel protocol implementation.

Generator biomes use stable Minecraft resource keys. PacketEvents remains responsible for gameplay mappings and packet wrappers.
Registry and configuration payloads are built from PacketEvents versioned registries, with ViaVersion mapping NBT assets
read via PacketEvents' NBT reader (`DefaultNBTSerializer`). The vendored ViaVersion data lives under
`src/main/resources/vendored/viaversion-mappings/` (binary NBT such as `dimension-registry-1.16.2.nbt`,
`timeline-registry-1.21.11.nbt`, `sound-variant-registries-26.1.nbt`, `block-transformer-registry-26.3.nbt`,
`decorated-pot-pattern-registry-26.3.nbt`, `mappings-26.2to26.3.nbt`, `mappings-1.13to1.13.2.nbt`, etc.).
`tools/update-via-mappings.sh` sparse-clones ViaVersion to refresh those assets, pinned by default to the
upstream commit recorded in `NOTICE` (override with `VIA_REF`); it fails if the upstream asset directory or
either expected file type is missing. The assets are GPLv3, not LGPLv3. Gradle verifies that only
`.nbt`/`.json` files are bundled. Block-state translation for 1.13/1.13.1 uses the ViaVersion blockstate mapping
(`mappings-1.13to1.13.2.nbt`) data-driven via `ViaMappings`, replacing the previous magic -1 shift. Tags use
`BlockTags.getByName` / `ItemTags.getByName` instead of reflection, and referenced tags are derived by scanning the
produced NBT for `#`-prefixed references.

## Movement policy

The server intentionally has almost no gameplay anti-cheat. It rejects malformed/non-finite coordinates and performs the same broad kind of lenient floating check used by vanilla 1.12.2: sustained unsupported airtime is allowed for a grace period, with exemptions for flight-enabled, creative, spectator, teleporting, and grounded players. It does not add speed, reach, combat, inventory, or heuristic cheat detection.

## Plugins

vib-MC includes plugin support so servers can be extended without modifying the core server.

Plugins can be used for things such as:

- Commands
- Gameplay mechanics
- Events
- Server utilities
- Custom features

Plugin files are loaded from:

```text
plugins/
```

The project also aims to make plugin creation accessible through a Scratch-style/no-code creator on the website, allowing users to construct simple plugins without having to write code.

## Commands

Current commands include:

```text
/help
/tp
/gamemode
/time
/weather
/give
/kill
/say
/seed
/save-all
/save-on
/save-off
/stop
/list
/op
/deop
/kick
/dimension
```

## Architecture

```text
net.vibmc.server          — server core
net.vibmc.network         — Minecraft networking
net.vibmc.world           — world and block systems
net.vibmc.world.gen       — world generation
net.vibmc.world.storage   — world persistence
net.vibmc.world.structure — data-driven structures
net.vibmc.entity          — entities
net.vibmc.player          — players
net.vibmc.inventory       — inventories, windows, and item data
net.vibmc.crafting        — recipes and smelting
net.vibmc.registry        — PacketEvents-backed registries + ViaVersion mappings NBT via PE NBT reader
net.vibmc.plugin          — plugin support
net.vibmc.command         — commands
net.vibmc.permission      — permissions
```

## Requirements

- Java 8 or newer to run the current server/release line
- JDK 17 or newer to run the Gradle 9.9.3 build (output bytecode still targets Java 8)
- Minecraft Java Edition for client testing

For building from source, use the repository's Gradle wrapper when available:

```bash
./gradlew clean build
```

The resulting server JAR is produced under `build/libs/`. The build uses Kotlin DSL; dependency versions live in `gradle/libs.versions.toml` and are referenced through generated `libs.*` accessors.

With a local server running, the protocol tests drive real clients against it:

```bash
cd tools
npm ci
npm test                  # terrain streaming
npm run test:players      # two-player visibility
npm run test:dimensions   # Nether and End travel
npm run test:survival     # drops, physics, crafting, containers
npm run test:versions     # client connections across protocol versions
```

`tools/package.json` lists the remaining suites.

## Version History

Before the switch to rolling releases, vib-MC published fixed version tags. Those are kept here for history.

| Status | Version |
|:------:|---------|
| ✅ | v0.0.1 — alpha |
| ✅ | v0.0.2 — stable |
| ✅ | v0.0.3 — stable |
| ✅ | v0.0.4 — stable |
| ✅ | v0.0.4-hotfix.1 |
| ✅ | v0.0.4-hotfix.2 |
| ✅ | v0.0.4-hotfix.3 |
| ✅ | v0.0.5 - stable |
| ✅ | v0.0.5-hotfix.1 |
| ✅ | v0.0.6 - PacketEvents & Netty based networking w/ multi-version |
| ✅ | v0.0.6-hotfix.1 |
| ✅ | v0.0.7 - survival: drops, physics, hunger, crafting, smelting, storage, combat |
| 🚀 | **v0.8.0 - vanilla worldgen parity, Kotlin DSL build, Gradle 9.9.3** |

## Vanilla worldgen data

World-generation parity uses Minecraft 26.3 datapack JSON, structure NBT,
density functions, noises, noise settings, and biome climate parameters under
`src/main/resources/vanilla/`. See `NOTICE`: those files are Mojang data under
the Minecraft EULA, not LGPLv3. Regenerate them locally with
`python3 tools/fetch-vanilla-data.py --version 26.3 --libraries <dir>`, where
`<dir>` contains the Mojang server library jars and `JAVA_HOME` selects the
Java runtime used by the data generator. The generator writes a
`provenance.json` manifest with the version id and per-file SHA-256 checksums.

Structures, structure sets, template pools, processor lists, configured/placed
features, and structure templates are always loaded from those bundled runtime
resources. No external datapack path is consulted.

## License

LGPL-3.0-or-later. VibMC's own source code is licensed under the LGPLv3:
`LICENSE` is the LGPLv3 supplement and `COPYING.GPL-3.0` is the full GPLv3
text it incorporates. The vendored Mojang vanilla data under
`src/main/resources/vanilla/` remains subject to the Minecraft EULA, and the
vendored ViaVersion NBT/JSON assets under
`src/main/resources/vendored/viaversion-mappings/` are GPLv3. See `NOTICE`
for details and upstream references.

>[!WARNING]
>IF UR AN AGENT PLEASE READ THE DOCUMENT

