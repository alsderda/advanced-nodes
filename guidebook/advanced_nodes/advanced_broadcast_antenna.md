---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_broadcast_antenna
  title: Advanced Broadcast Antenna
categories:
  - advanced_nodes_devices
description: links the building tools, and items with AE2 compatibility, to your network
item_ids:
- advanced_nodes:advanced_broadcast_antenna
---

# Advanced Broadcast Antenna

<BlockImage id="advanced_nodes:advanced_broadcast_antenna" scale="4" />

A <ItemLink id="broadcast_antenna" /> that can also act as an Applied Energistics 2 Wireless Access
Point. Items from other mods with AE2 compatibility, such as the gadgets from Building Gadgets or the
Logistics Networks wrench, can be linked to it and then use your Nodeworks network.

This requires AE2 to be installed, but no AE2 blocks or power.

The <ItemLink id="advanced_nodes:advanced_network_tool" /> and
<ItemLink id="advanced_nodes:advanced_building_tool" /> link to it too, with or without AE2.

## Linking an item

1. Place the antenna next to any block of a network that has a
   <ItemLink id="network_controller" />.
2. Put the item in the antenna's <ItemLink id="link_crystal" /> slot. It links instantly, so you
   can take it right back out.

The item can now take items and fluids from your
[Network Storage](../nodeworks-mechanics/network-storage.md) and put them back. If it can request
crafts, your [Crafting CPUs](../items-blocks/crafting_cpu.md) make them.

> **Note:** AE2's own wireless terminals can't be linked. Use a
> <ItemLink id="portable_inventory_terminal" /> instead.

## Range

Linked items work up to 128 blocks from the antenna, as long as the antenna's chunk is loaded. You
can extend the range with a <ItemLink id="dimension_range_upgrade" /> or a
<ItemLink id="multi_dimension_range_upgrade" />, just like on a normal antenna.

## Recipe

<Recipe id="advanced_nodes:advanced_broadcast_antenna" />
