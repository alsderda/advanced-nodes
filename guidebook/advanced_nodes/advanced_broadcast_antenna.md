---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_broadcast_antenna
  title: Advanced Broadcast Antenna
categories:
  - advanced_nodes_devices
description: links other mods' AE2 items to a Nodeworks network
item_ids:
- advanced_nodes:advanced_broadcast_antenna
---

# Advanced Broadcast Antenna

<BlockImage id="advanced_nodes:advanced_broadcast_antenna" scale="4" />

A <ItemLink id="broadcast_antenna" /> that other mods also take for an Applied
Energistics 2 Wireless Access Point. Items that link to an AE2 network, like Building
Gadgets or the Logistics Networks wrench, then use your Nodeworks network instead.

1. Place it next to a block of a network with a <ItemLink id="network_controller" />.
2. Put the item in the slot for the <ItemLink id="link_crystal" />. It is linked at once,
   so you can take it straight out again.

Linked items can take items and fluids from the network's Storage Cards and put them
back. Items that can request crafts, of items or fluids, use the network's Crafting CPUs.

It needs no AE2 blocks or power, only the AE2 mod.

## Range

Linked items work within 128 blocks of the antenna. The
<ItemLink id="dimension_range_upgrade" /> and
<ItemLink id="multi_dimension_range_upgrade" /> extend that as they do for a
Link Crystal, which the antenna still pairs. The antenna's chunk has to be loaded.

AE2's own wireless terminals can't be linked. Use a
<ItemLink id="portable_inventory_terminal" /> for that.

<Recipe id="advanced_nodes:advanced_broadcast_antenna" />
