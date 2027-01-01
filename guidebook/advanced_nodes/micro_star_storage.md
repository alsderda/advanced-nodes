---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:micro_star_storage
  title: Micro Star Storage
categories:
  - advanced_nodes_devices
description: stores items or fluids in bulk
item_ids:
- advanced_nodes:micro_star_storage
---

# Micro Star Storage

<GameScene zoom="2" interactive={true}>
  <ImportStructure src="assets/assemblies/micro_star_storage.snbt" />
</GameScene>

Build a solid 4×4×4 cube. Connect a <ItemLink id="pipe" /> and FE power to separate edge or corner blocks.
No node or card required.

The black hole inside gets bigger and brighter with the total amount stored. Adding Nether Stars brings more comets around it, up to twelve.

**Overflow is destroyed**, even when pulling from other storage.

## Slots

Modpacks can change the numbers on this page. The cube’s screen shows the ones that apply.

The cube starts with 4 slots. Each <ItemLink id="minecraft:nether_star" /> adds one, up to 256.
The slot cost depends on the storage limit.

| | 32-bit | 64-bit |
|---|---|---|
| Each kind of item | 1 | 16 |
| Each fluid | 4 | 64 |


Choose 32-bit for 2,147,483,647 units per type or 64-bit for about 9.2 quintillion.
To switch to 64-bit, free up enough slots first. To switch back, reduce any amounts above the 32-bit limit.

## The list

1. While the list is empty, use the third button on the right to choose stackable items or fluids.
2. Click **+**, drag from JEI or click an empty slot with an item or filled bucket. Fluid amounts use mB.
3. Leave **Whitelist only** on for listed types. **Auto accept** assigns free slots to new types.

Variants use separate slots. Click **x** on an empty entry to free its slot.

## Pulling from other storage

**Pull** collects only what’s on the list, even with **Auto accept**. It skips higher-priority storage
and other cubes pulling at the same priority. Set priority and channel as on a [Storage Card](../items-blocks/storage_card.md).

## FE

Power use depends on the largest amount of any one item or fluid.

| Most of one item, or mB of one fluid | FE per tick |
|---|---|
| 1 | 5 |
| 1,000 | about 100 |
| 1 million | about 1,900 |
| 2.1 billion (32-bit limit) | 50,000 |
| 1 trillion | about 340,000 |
| 9.2 quintillion (64-bit limit) | 50 million |


Without power, the cube keeps its contents but the network can’t access them. It restarts once it has enough FE for five seconds.

## Breaking and moving it

Sneak to mine. **Mining the last block destroys all contents and Nether Stars.**

Move one layer at a time to the opposite face. Rebuild the cube to resume use.
With a Cut and Paste Gadget or AE2 spatial storage, move all 64 blocks together. Copies start empty.

## Recipe

<Recipe id="advanced_nodes:micro_star_storage" />
