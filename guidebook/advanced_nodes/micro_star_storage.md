---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:micro_star_storage
  title: Micro Star Storage
categories:
  - advanced_nodes_devices
description: stores billions of items or mB
item_ids:
- advanced_nodes:micro_star_storage
---

# Micro Star Storage

<GameScene zoom="2" interactive={true}>
  <ImportStructure src="assets/assemblies/micro_star_storage.snbt" />
</GameScene>

Build a solid 4×4×4 cube. Connect a <ItemLink id="pipe" /> and FE power to separate edge or corner blocks.
No node or card required.

**Overflow is destroyed**, even when pulling from other storage.

## Slots

Start with 4 slots. Each <ItemLink id="minecraft:nether_star" /> adds one, up to 256.
The limit determines the slot cost per type.

| | 32-bit | 64-bit |
|---|---|---|
| Each kind of item | 1 | 16 |
| Each fluid | 4 | 64 |


Choose 32-bit for 2,147,483,647 units per type or 64-bit for about 9.2 quintillion.
Switching requires enough slots and a limit that fits the contents.

## The list

1. While the list is empty, use the third button on the right to choose stackable items or fluids.
2. Click **+**, drag from JEI or click an empty slot with an item or filled bucket. Fluid amounts use mB.
3. Leave **Whitelist only** on for listed types. **Auto accept** assigns free slots to new types.

Variants count separately. Empty entries keep their slots until you click **x**.
Sorting leaves script slot numbers unchanged, including `network:get('micro_star'):slots(3)`.

## Pulling from other storage

**Pull** collects listed types only, even with **Auto accept**. It skips higher-priority storage and other
pulling units at equal priority. Set priority and channel as on a [Storage Card](../items-blocks/storage_card.md).

**Pull continues at the limit and destroys excess stock.**

## FE

Only the largest stored amount sets the cost.

| Most of one item, or mB of one fluid | FE per tick |
|---|---|
| 1 | 5 |
| 1,000 | about 100 |
| 1 million | about 1,900 |
| 2.1 billion (32-bit limit) | 50,000 |
| 1 trillion | about 340,000 |
| 9.2 quintillion (64-bit limit) | 50 million |


Without power, stock stays safe but unavailable. Supply five seconds of FE to restart.

## Breaking and moving it

Sneak to mine. **Mining the last block destroys all contents and invested stars.**

Move one layer at a time to the opposite face. Rebuild the cube to resume use.
With a Cut and Paste Gadget or AE2 spatial storage, move all 64 blocks together. Copies start empty.

Expand older 2×2×2 cubes to 4×4×4 to access their contents.

Admins can run `/advanced_nodes micro_star check` to find missing structures.
Rule out a move before using `/advanced_nodes micro_star delete <id>`. This destroys the contents.

## Recipe

<Recipe id="advanced_nodes:micro_star_storage" />
