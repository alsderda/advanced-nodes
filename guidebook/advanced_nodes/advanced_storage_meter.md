---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_storage_meter
  title: Advanced Storage Meter
categories:
  - advanced_nodes_devices
description: a Storage Meter that also watches fluids
item_ids:
- advanced_nodes:advanced_storage_meter
---

# Advanced Storage Meter

<BlockImage id="advanced_nodes:advanced_storage_meter" scale="4" />

A <ItemLink id="storage_meter" /> that can also watch fluids. It gives off a redstone signal
when your network has less of something than the amount you set. While your
<ItemLink id="network_controller" /> is missing or in an unloaded chunk, it shows nothing and gives no
signal.

## Choosing what to watch

Right-click the meter with an item to watch it, or open the meter with an empty hand and:

- click its slot with an item
- shift-click an item in your inventory
- drag an item or a fluid in from JEI

To clear the slot, click it with an empty hand.

The meter counts every Storage Card on the network. Set a channel if it should only count some of
them.

## Fluids

To watch a fluid, put a bucket of it in the slot and press the button beside it. Press the button
again to go back to watching the bucket itself.

The meter counts the fluid in all tanks that have a Storage Card. The amount is in mB, and one
bucket is 1000 mB.

## Autocraft

Turn on **Autocraft** and your network crafts whatever is missing. This works for fluids too, if
you have a [Processing Set](../items-blocks/recipe_sets.md#processing-set) that makes them.

If your fluid comes from a pump instead, use the redstone signal to switch the pump on.

## Recipe

<Recipe id="advanced_nodes:advanced_storage_meter" />
