---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_multi_processing_handler
  title: Advanced Multi-Processing Handler
categories:
  - advanced_nodes_autocrafting
description: distributes batches across machines
item_ids:
- advanced_nodes:advanced_multi_processing_handler
---

# Advanced Multi-Processing Handler

<BlockImage id="advanced_nodes:advanced_multi_processing_handler" scale="4" p:facing="south" />

Tick the recipes to run. The other settings are on the buttons to the left of the window.

- Choose **By label** and pick a [label](./advanced_processing_set.md#recipe-labels) to run all its recipes.
- Pick the channels of the input and output Storage Cards with **Insert** and **Extract**.
- Enable [Work in Batches](../items-blocks/processing_handler.md#work-in-batches) and **Distributed** to share whole batches evenly among machines of equal priority.
- Set **Parallel** to **Per Input Card** to run several recipes at once, one per input card.
- Set **Refill** to **When Half Empty** or **Continuously** if machines that work on several batches at once run partly idle
  during large orders.
- Turn on **Shared Timeout** if crafts fail while a slow machine is still busy with other crafts. Crafts sent from then on
  only time out once the machine makes nothing at all.

Machines that are slow, lose power or make byproducts work better with an [Advanced Interface Handler](./advanced_interface_handler.md).

## Recipe

<Recipe id="advanced_nodes:advanced_multi_processing_handler" />
