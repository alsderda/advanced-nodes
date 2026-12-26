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

## Tools <ItemImage scale="0.5" id="advanced_nodes:advanced_network_tool" />

<CategoryIndexDescriptions category="advanced_nodes_tools" />

## Upgrading <ItemImage scale="0.5" id="advanced_nodes:advanced_upgrade" />

<CategoryIndexDescriptions category="advanced_nodes_upgrade" />

## Example: one set of furnaces for all smelting

1. Give each smelting recipe the label `smelting`, using
   [Advanced Processing Sets](./advanced_processing_set.md).
2. Put the Sets in [Advanced Processing Storage](./advanced_processing_storage.md).
3. Open your [Advanced Multi-Processing Handler](./advanced_multi_processing_handler.md), switch to
   **Labels** and pick `smelting`.

When you add another recipe with that label, the furnaces can use it right away. With an
[Advanced Terminal](./advanced_terminal.md) you can do steps 1 and 2 on one screen.

## Calculations

Every field for an amount or another whole number can do math. Type `13*7` and press `Enter`, or click
somewhere else, to get 91. The result shows while you type.

- `+`, `-`, `*` and `/`, and brackets. `x` works for `*` too.
- `k`, `m`, `b` and `t` for thousand, million, billion and trillion: `1.5k` is 1500.

Results are rounded down. A result over the field's limit becomes the limit.

## More help

- [Choose which CPU gets a craft](../items-blocks/network_controller.md#cpu-order)
- [Craft with fluids](../nodeworks-mechanics/autocrafting.md#crafting-with-fluids)
- [Use named or enchanted ingredients](../items-blocks/recipe_sets.md)
- [Keep a batch together in one machine](../items-blocks/processing_handler.md#work-in-batches)
- [Empty buckets into storage](../items-blocks/inventory_terminal.md)
- [Filter fluids on a Storage Card](../items-blocks/storage_card.md#rules)
- [Check why automation stops when you leave](../items-blocks/network_controller.md#chunk-loading)
- [Keep items in stock with a script](../lua-api/stocker.md)
