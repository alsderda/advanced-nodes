---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_network_tool
  title: Advanced Network Tool
categories:
  - advanced_nodes_tools
description: builds networks and copies node settings
item_ids:
- advanced_nodes:advanced_network_tool
---

# Advanced Network Tool

<ItemImage id="advanced_nodes:advanced_network_tool" scale="2" />

Sneak and right-click an <ItemLink id="advanced_nodes:advanced_broadcast_antenna" /> to link.
Stay in antenna range to use storage.

## Building

1. Press `G`. Click an empty slot or drag in a network block from JEI. Drag to reorder, click to remove.
2. Shift-scroll to select a block. Right-click to place from inventory first, then storage.
3. Sneak and right-click to place against a screen or turn a pipe into the selected node type.

With **Instant placing**, hold right-click to build toward you. Fly up for pillars or sneak backwards for bridges.
Keep holding within reach while missing blocks arrive.

## Settings

- **Turn pipes into** selects regular or Advanced Nodes.
- **Request more at** sets the remaining stock that triggers an order. **Batch size** sets how many to craft.
  Supply a recipe and a <ItemLink id="crafting_core" />.
- **Pick up to storage** sends selected blocks and the chosen node type to storage.
  Keep the tool in your hotbar or offhand. Renamed blocks stay in inventory.

## Configuration mode

Press `G` and click the bricks. Right-click a node to copy its cards, settings and disconnected sides.
Shift-right-click another node to **replace its setup**. Click the gear to resume building.

The tool reuses cards, takes blanks from inventory or storage and orders the rest.
Spare cards return to storage or inventory. Advanced cards need an Advanced Node.

## Cards in node screens

Carry the tool to see stored and craftable cards in nodes. Click to install on the current side.
Choose a preset if prompted. Cards marked **+** arrive after crafting.

Drop cards on the panel to store them. Right-click to store one.

## Enchantments

Both tools accept all three enchantments.

- **Slot Capacity** adds 3 slots per level to the initial 9. Removing it clears the extra slots.
- **Tool Reach** adds one block per level. Beyond 8 blocks, network blocks won't open their screens.
- **Pickup** mines selected blocks and the chosen node type with Silk Touch at about four blocks per second.

A table offers Slot Capacity and Tool Reach up to level V. Combine two level V enchantments in an anvil for VI.
Apothic Enchanting allows IX. In the Mystical Agriculture Enchanter, use unenchanted tools or books.

## Recipe

<Recipe id="advanced_nodes:advanced_network_tool" />
