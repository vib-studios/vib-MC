# Structure Parity (26.3)

This document tracks structure-system parity status for vib-mc as of 2026-11-27.

## Current implementation

- Data-driven templates (`.vstruct`), pools (`.vpool`), and composites (`.vstructure`) loaded by `StructureCatalogLoader` / `StructureLoader`.
- Deterministic standalone placement via hash cell grid, biome filter, spacing/chance, and exclusion zones.
- Deterministic composite placement near spawn with dry-footprint search, terrain/surface anchoring, rotation, and pool resolution.
- Registered resources currently include `oak_tree` and a spawn village composite (`structures/index.txt`).

## Implemented/partially addressed

- Structure placement avoids obvious invalid overwrites in chunk-local placement checks (bedrock/portal/end portal frame/leaves/water-lava safeguards in `StructureRegistry`).
- Composite placement prefers dry footprints above sea level and caches placement by world+seed+composite.
- Exclusion zones prevent configured structure overlap around composites.
- Template/pool/composite validation fails on unknown references and empty pools.

## Huge 26.3 gaps (not feasible as a small incremental patch)

These gaps correspond to open parity issues including #737 and #754:

- **Structure sets / placement rules**: No 26.3 structure set system (spacing/separation/salt/spread type/frequency reduction/exclusion zones as data), no biome tag/constrained placement parity, no dimension-specific placement configs beyond basic environment fields.
- **Jigsaw / processor pipeline**: No jigsaw structure pools, jigsaw pieces, template pools with projection/terrain matching, structure processors/rules, or start/piece bounding-box generation pipeline.
- **Structure starts / references**: No separated structure start/reference storage in chunks/region data, no structure bounding boxes persisted for mobs/loot/feature interactions.
- **Coverage**: Only oak tree + spawn village are registered. Missing 26.3 structures include mineshafts, strongholds, buried treasure, ocean ruins/monuments, desert pyramids, jungle temples, igloos, biome villages, pillager outposts, ruined portals, shipwrecks, swamp huts, woodland mansions, ancient cities, trial chambers, nether fortresses/bastions/ruined portals, end cities, etc.
- **Terrain adaptation / integrity**: No terrain matching/beard/thin/beard-box adaptations, no rigid/jigsaw rotation/pivot parity rules, no waterlogging/processor parity.
- **Loot/entities/NBT**: Template format does not carry block entities, entities, loot tables, jigsaw data, or structure metadata needed for 26.3 parity.

## Suggested staged follow-up

1. Add structure metadata model: structure set, placement, start, piece, bounding box, and chunk structure references.
2. Introduce data-driven registry format for 26.3 structure sets/structures/templates/processors; keep existing vstruct loader as legacy adapter.
3. Implement deterministic start placement and chunk structure reference persistence before generating pieces.
4. Add jigsaw assembler and processor pipeline with tests for spacing/separation/biome constraints.
5. Port high-value structures first (villages variants, ruined portals, shipwrecks, temples/monuments, strongholds) with seed fixtures.

## Validation notes

- Existing structure tests should continue to pass for current oak tree + spawn village behavior.
- New parity tests should be deterministic and seed-fixed; avoid broad worldgen snapshots while 26.3 parity is incomplete.
