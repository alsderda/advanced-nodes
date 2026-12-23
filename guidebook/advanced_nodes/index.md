---
navigation:
  title: Advanced Nodes
  icon: advanced_nodes:advanced_multi_processing_handler
  position: 25
---

# Advanced Nodes

Advanced Nodes is an add-on for Nodeworks. This section covers all of its items and blocks.

The add-on also changes a few things about Nodeworks itself. On those pages, look for a note that
starts with **Advanced Nodes**.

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

## Example: one set of furnaces for all smelting

1. Give each smelting recipe the tag `smelting`, using
   [Advanced Processing Sets](./advanced_processing_set.md).
2. Put the Sets in [Advanced Processing Storage](./advanced_processing_storage.md).
3. Open your [Advanced Multi-Processing Handler](./advanced_multi_processing_handler.md), switch to
   **Tags** and pick `smelting`.

When you add another recipe with that tag, the furnaces can use it right away. With an
[Advanced Terminal](./advanced_terminal.md) you can do steps 1 and 2 on one screen.

## Changes to Nodeworks

- [Crafting CPUs](../items-blocks/crafting_cpu.md#multiple-cpus): a craft uses the smallest CPU it
  fits in, and recipes can use fluids.
- [Recipe Sets](../items-blocks/recipe_sets.md): there is a new **Metadata** button, and Processing
  Sets can use fluids.
- [Multi-Processing Handler](../items-blocks/multi_processing_handler.md#sharing-batches): crafts are
  shared between machines.
- [Inventory Terminal](../items-blocks/inventory_terminal.md): you can empty buckets into your
  network.
- [Storage Card](../items-blocks/storage_card.md#rules): rules work for fluids too.
- [Stocker](../lua-api/stocker.md) and [presets](../lua-api/presets.md): having many of them causes
  less lag.

## Good to know

### Crafts can start a little late

To keep large networks from causing lag, your network checks its storage once a second, or four times
a second while someone has a terminal open. Automatic crafts, like those from a Stock Manager, can
therefore start a second or two late. Anything you do in a terminal yourself is always up to date.

Server owners can change both times in Nodeworks' server config, with `storageCheckIntervalTicks` and
`storageCheckIntervalTerminalOpenTicks`.

### Keep the Network Controller loaded

If the chunk with your <ItemLink id="network_controller" /> unloads, the rest of the network pauses
until it's loaded again. You can still put items in and take them out at an Inventory Terminal, but
crafting and automation stop.
