---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_multi_processing_handler
  title: Advanced Multi-Processing Handler
categories:
  - advanced_nodes_autocrafting
description: shares recipes across machines
item_ids:
- advanced_nodes:advanced_multi_processing_handler
---

# Advanced Multi-Processing Handler

<BlockImage id="advanced_nodes:advanced_multi_processing_handler" scale="4" p:facing="south" />

Use the button beside search to pick **Recipes** individually or choose one **Label** in **Labels** mode.
Only the active mode applies.

A [label](./advanced_processing_set.md#recipe-labels) includes future recipes in
[Advanced Processing Storage](./advanced_processing_storage.md). If a recipe is missing, release it
from its current Handler, card or script.

## Distributed

Enable [Work in Batches](../items-blocks/processing_handler.md#work-in-batches) and **Distributed**
to split work evenly between equal-priority machines. Eight furnaces get five batches each from an order of 40.

Otherwise the Handler fills one machine at a time.

## Parallel

- **Off** runs one recipe at a time.
- **Per Input Card** keeps different recipes separate. One recipe can occupy several cards.
- **On** sends recipes wherever they fit.

Add Co-Processors to the [CPU](../items-blocks/crafting_cpu.md) for parallel steps in one craft.

For [fluids](../nodeworks-mechanics/autocrafting.md#crafting-with-fluids), put input cards on tanks to fill and output cards on tanks to drain.

## Recipe

<Recipe id="advanced_nodes:advanced_multi_processing_handler" />
