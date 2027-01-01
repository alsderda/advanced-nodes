---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_network_tool
  title: Advanced Network and Building Tools
categories:
  - advanced_nodes_tools
description: build from storage and restock automatically
item_ids:
- advanced_nodes:advanced_network_tool
- advanced_nodes:advanced_building_tool
---

# Advanced Network and Building Tools

<Row>
  <ItemImage id="advanced_nodes:advanced_network_tool" scale="2" />
  <ItemImage id="advanced_nodes:advanced_building_tool" scale="2" />
</Row>

Both tools build from network storage and order more blocks as you run low.

- **Advanced Network Tool** places network blocks, installs cards and copies node setups.
- **Advanced Building Tool** places blocks from any mod except blocks that float on water.

## Building

1. Sneak and right-click an <ItemLink id="advanced_nodes:advanced_broadcast_antenna" /> to link.
2. Press `G` to choose blocks. Click an empty slot or drag a block from JEI.
   Or look at a block and press Shift + pick block (middle mouse button). It goes in a free slot, or replaces the
   selected block when all slots are full.
3. Shift-scroll to switch blocks. Right-click to place one. Blocks in your inventory get used first.

Enable **Instant placing** and hold right-click to build a straight line toward you.

- With **Request more at** set to 8 and **Batch size** to 64, the tool orders 64 blocks when 8 remain.
- Enable **Pick up to storage** to send blocks on your list straight to storage as you pick them up.
  Keep the tool in your hotbar or offhand.

## Enchantments

- **Slot Capacity** adds 3 slots per level to the initial 9, or as many as your modpack sets. Removing it clears the extra slots.
- **Tool Reach** adds one block per level. Beyond 8 blocks, network blocks won't open their screens.
- **Pickup** quickly mines selected blocks with Silk Touch.

An enchanting table gives up to level V for Slot Capacity and Tool Reach. Combine two level V enchantments in an anvil for VI.
Apothic Enchanting allows IX. In the Mystical Agriculture Enchanter, use unenchanted tools or books.

## Advanced Network Tool

### Configuration mode

Press `G` and click the bricks to switch modes. Right-click a node to copy its cards, settings and disconnected sides.
Shift-right-click another node to **replace its setup**. Click the gear to resume building.

The tool reuses cards, takes blanks from inventory or storage and orders the rest.
Spare cards return to storage or inventory.

### Cards in node screens

Carry the tool to see available cards when you open a node. Click a card to install it on the current side.
The network crafts cards marked **+** before installing them.

Drop cards on the panel to store them. Right-click to store one.

### Converting pipes

Sneak and right-click a pipe to turn it into a regular or Advanced Node. Press `G` to choose the type.

## Recipes

<Recipe id="advanced_nodes:advanced_network_tool" />
<Recipe id="advanced_nodes:advanced_building_tool" />
