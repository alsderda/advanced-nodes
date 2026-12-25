---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_network_tool
  title: Advanced Network Tool
categories:
  - advanced_nodes_tools
description: builds networks from your storage, orders more parts and adds your cards to node screens
item_ids:
- advanced_nodes:advanced_network_tool
---

# Advanced Network Tool

<ItemImage id="advanced_nodes:advanced_network_tool" scale="2" />

Builds your network with parts straight from [Network Storage](../nodeworks-mechanics/network-storage.md),
and orders more before you run out.

## Linking

Sneak and right-click an <ItemLink id="advanced_nodes:advanced_broadcast_antenna" /> next to your network, or
put the tool in the antenna's slot for a moment. The antenna's range counts, and its range upgrades work here too.

## Building

- **Shift + scroll** goes through the blocks of Nodeworks and Advanced Nodes.
- **Right-click** places the selected block. Blocks with a screen open it instead, sneak to place against them.
- **Sneak + right-click a <ItemLink id="pipe" />** turns it into a Node or Advanced Node.

**Instant placing** in the settings makes building fast: hold right-click and move, and blocks are placed as fast as
you go, without gaps. The first block decides where they go:

- They stay in its layer and follow your crosshair, over empty air too. Click the ground for a floor, a wall for a wall,
  or the side of the floor you stand on for a bridge.
- Blocks that ran out or had something in the way are added later, while they are in reach. If a bridge has ended,
  aim at its end again to go on.
- It builds in free places only, so half slabs that are already there don't become full blocks.
- Move straight away from the block you clicked for a line. Jump or fly up above it for a pillar.

The tool uses what you carry first, then what is in storage. Replaced pipes and empty buckets go to storage.

## Settings

Press `G` while you hold the tool. You can change the key in the controls.

- **Batch size:** how many of a block are requested at once.
- **Request more at:** how many of a block may be left before more are requested, so you can keep building. At 0
  that happens when the last one is gone.
- **Instant placing:** see above.
- **Turn pipes into:** a Node or an Advanced Node.
- **The blocks:** click one to turn it on or off. Shift + scroll stops at those with a green border and skips
  those with a red one. Drag a block to another place to change the order.

Crafts need a <ItemLink id="crafting_core" /> and a recipe on the network. A message above the hotbar tells you what
is requested and when it is done. If all Crafting CPUs are busy, the request waits for one.

## Cards in node screens

While you carry the tool, every node screen shows the cards your network has or can craft. A `+` marks cards
that are only crafted.

- Click a card to put it in the side you're looking at. If it has to be crafted, it goes in by itself once it's done.
- If you have configured cards of that kind, clicking opens a list with the blank card and each configured one.
- Drop cards on the panel to store them. Right-click drops one.

## Recipe

<Recipe id="advanced_nodes:advanced_network_tool" />
