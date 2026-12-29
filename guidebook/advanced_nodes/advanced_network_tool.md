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

## Configuration mode

Press `G` and click the bricks beside the title to switch from building to configuration. Click the gear to switch back.

- **Right-click** a Node or Advanced Node to copy its cards, their settings and the sides disconnected with a wrench.
- **Shift + right-click** another node to replace its setup. Cards keep their sides and slots. You can paste again.

The tool reuses cards in the destination, takes blank cards from your inventory and linked storage, then orders
missing cards. They go into their slots when ready. Spare cards go to storage or back to you.
Advanced cards still need an Advanced Node.

## Building

- **Shift + scroll** goes through the blocks you chose in the settings.
- **Right-click** places the selected block. Blocks with a screen open it instead, sneak to place against them.
- **Sneak + right-click a <ItemLink id="pipe" />** turns it into a Node or Advanced Node.

With **Instant placing** on in the settings, hold right-click to build a straight column from the face you click:

- It goes on while the next block is closer to your head. From the ground or a ceiling it stops at head height, from a
  wall it stops in front of you.
- Keep holding and move to make it longer: fly up for a pillar, or sneak backwards over an edge for a bridge.
- It waits at anything in the way. Blocks that ran out are added later, while you hold and they are in reach.

The tool uses what you carry first, then what is in storage. Replaced pipes and empty buckets go to storage.

## Settings

Press `G` while you hold the tool. You can change the key in the controls.

- **Batch size:** how many of a block are requested at once.
- **Request more at:** how many of a block may be left before more are requested, so you can keep building. At 0
  that happens when the last one is gone.
- **Instant placing:** see above.
- **Pick up to storage:** the blocks in its slots, and the node chosen under **Turn pipes into**, go to your
  network's storage when you pick them up. The tool can be anywhere in your hotbar or in your offhand, whatever you
  hold. Blocks with other data than the tool places, such as a renamed one, go to your inventory, and so does
  everything while the network is out of reach or its storage is full.
- **Turn pipes into:** a Node or an Advanced Node.

Crafts need a <ItemLink id="crafting_core" /> and a recipe on the network. A message above the hotbar tells you what
is requested and when it is done. If all Crafting CPUs are busy, the request waits for one.

## Choosing blocks

A new tool has no blocks yet. Its settings have 9 slots for blocks of Nodeworks and Advanced Nodes:

- Click an empty slot to choose from a list of them, or drag one in from JEI.
- Click a block to remove it, or drag it to another slot.

**Shift + scroll** goes through them in this order. The Slot Capacity enchantment adds more slots.

## Enchantments

Both this tool and the <ItemLink id="advanced_nodes:advanced_building_tool" /> can have all three at once. You get them
from an enchanting table, on the tool or on a book, or from the Enchanter of Mystical Agriculture.

- **Slot Capacity:** 3 more slots per level. Without the enchantment, the blocks in those slots are gone too.
- **Tool Reach:** 1 more block of reach per level while you hold the tool, for everything you click or mine.
  Nodeworks and Advanced Nodes blocks more than 8 blocks away don't open their screen, a click places against them.
- **Pickup:** mines the blocks in the tool's slots at about four per second, however hard they are, and they drop
  as with Silk Touch and the right tool. Here it also mines the node chosen under **Turn pipes into**. With
  **Pick up to storage** on they go straight to your network.

Slot Capacity and Tool Reach go up to level V in an enchanting table, and to level VI in an anvil: use a level V book
on a tool or book with level V. With Apothic Enchanting installed they go up to level IX.

The Enchanter only takes tools without other enchantments, so make the others on books and add them in an anvil.

## Cards in node screens

While you carry the tool, every node screen shows the cards your network has or can craft. A `+` marks cards
that are only crafted.

- Click a card to put it in the side you're looking at. If it has to be crafted, it goes in by itself once it's done.
- If you have configured cards of that kind, clicking opens a list with the blank card and each configured one.
- Drop cards on the panel to store them. Right-click drops one.

## Recipe

<Recipe id="advanced_nodes:advanced_network_tool" />
