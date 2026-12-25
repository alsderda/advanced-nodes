---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_building_tool
  title: Advanced Building Tool
categories:
  - advanced_nodes_tools
description: builds with any blocks you choose from your storage and orders more of them
item_ids:
- advanced_nodes:advanced_building_tool
---

# Advanced Building Tool

<ItemImage id="advanced_nodes:advanced_building_tool" scale="2" />

Builds with up to 18 blocks of your choice, from any mod, straight from
[Network Storage](../nodeworks-mechanics/network-storage.md). It orders more before you run out.

It links, places and orders like the <ItemLink id="advanced_nodes:advanced_network_tool" />, but doesn't turn
pipes into nodes or show cards in node screens.

## Choosing blocks

Press `G` while you hold the tool. You can change the key in the controls.

- Click a slot with a block, Shift-click a block in your inventory, or drag one from JEI. You keep the block.
  Lily pads and other blocks that float on water don't fit.
- Click a slot with nothing on the cursor to clear it, or drag its block to another slot.

**Shift + scroll** goes through these blocks, and **right-click** places the selected one. **Batch size** is how
many are requested at once, and **Request more at** how many of a block may be left before that happens.

With **Instant placing** on, hold right-click to build a straight column from the face you click. See the
<ItemLink id="advanced_nodes:advanced_network_tool" /> for where it stops.

With **Pick up to storage** on, the blocks in these slots go to your network's storage when you pick them up. The
tool can be anywhere in your hotbar or in your offhand.

## Recipe

<Recipe id="advanced_nodes:advanced_building_tool" />
