# Structure parity (26.3)

vib-MC loads vanilla structure data from the bundled Minecraft 26.3 datapack
under `src/main/resources/vanilla/data/minecraft/`. There is no custom
`.vstruct`/`.vpool`/`.vstructure` format and no external `structures/` override
path. Generation is skipped when `generate-structures=false`.

## Bundled resources and runtime use

- `worldgen/structure/*.json` — structure definitions, start pools, biome filters.
- `worldgen/structure_set/*.json` — random-spread placement, salt, spacing, separation, weighted structure entries.
- `worldgen/template_pool/*.json` — jigsaw pools, fallbacks, entries and processor references.
- `worldgen/processor_list/*.json` — block/axis/rotation processor rules.
- `structure/**/*.nbt` — vanilla templates, including palette blocks and jigsaw joints.

`VanillaStructureCatalog` parses these resources; `VanillaStructureRegistry`
picks seed-stable candidates, applies biome/dimension filters, and assembles
jigsaw starts with pool resolution, rotation and processors. The Overworld and
Nether are decorated; the End is excluded.

## Remaining parity gaps

- Only `random_spread` structure-set placement is implemented; other vanilla placement types are skipped.
- Processor support covers block, axis and rotation rules, not every vanilla processor type.
- Templates restore blocks and jigsaw joints, but not block entities, entities or loot tables.
- Structure starts/references and bounding boxes are not persisted in chunk data.
- Terrain adaptation, waterlogging and rigid/jigsaw boundary details are simplified.
