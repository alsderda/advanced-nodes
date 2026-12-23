---
navigation:
  title: Advanced Nodes
  icon: advanced_nodes:advanced_multi_processing_handler
  position: 25
---

# Advanced Nodes

An add-on for Nodeworks. This section has everything it adds. Where it changes how Nodeworks itself
works, the page about that has a note that starts with **Advanced Nodes**.

## Nodes & Cards <ItemImage scale="0.5" id="advanced_nodes:advanced_node" />

<CategoryIndexDescriptions category="advanced_nodes_cards" />

## Terminals <ItemImage scale="0.5" id="advanced_nodes:advanced_terminal" />

<CategoryIndexDescriptions category="advanced_nodes_terminals" />

## Autocrafting <ItemImage scale="0.5" id="advanced_nodes:advanced_multi_processing_handler" />

<CategoryIndexDescriptions category="advanced_nodes_autocrafting" />

## Devices <ItemImage scale="0.5" id="advanced_nodes:advanced_storage_meter" />

<CategoryIndexDescriptions category="advanced_nodes_devices" />

## Upgrading <ItemImage scale="0.5" id="advanced_nodes:advanced_upgrade" />

<CategoryIndexDescriptions category="advanced_nodes_upgrade" />

## One furnace bank for every smelting recipe

1. Give each [Advanced Processing Set](./advanced_processing_set.md) the tag `smelting`.
2. Put the Sets in [Advanced Processing Storage](./advanced_processing_storage.md).
3. Open the [Advanced Multi-Processing Handler](./advanced_multi_processing_handler.md), switch to **Tags** and select `smelting`.

New Sets with that tag join automatically. An [Advanced Terminal](./advanced_terminal.md) can write
the Sets and put them in storage for you.

## Changes to Nodeworks

- [Crafting CPUs](../items-blocks/crafting_cpu.md#multiple-cpus): crafts go to the smallest CPU they
  fit in, and can use fluids.
- [Recipe Sets](../items-blocks/recipe_sets.md): a Metadata setting, and fluids in Processing Sets.
- [Multi-Processing Handler](../items-blocks/multi_processing_handler.md#sharing-batches): shares a
  craft across its machines.
- [Inventory Terminal](../items-blocks/inventory_terminal.md): empties buckets into the network.
- [Storage Card](../items-blocks/storage_card.md#rules): its rules apply to fluids too.
- [Stocker](../lua-api/stocker.md) and
  [presets](../lua-api/presets.md): wait and start without slowing the
  server down.

## Big networks

The network checks its storage once a second, and four times a second while a player has a
terminal open. Crafts that start by themselves, from a Stock Manager for example, can be a second
or two late. What you do in a terminal always uses what is there at that moment. Both times are
settings in Nodeworks' server config, `storageCheckIntervalTicks` and
`storageCheckIntervalTerminalOpenTicks`.

If the chunk of the <ItemLink id="network_controller" /> unloads, the parts of the network that
are still loaded pause until it is back. You can still put items in and take them out at an
Inventory Terminal there, but nothing moves by itself and nothing can be crafted.
