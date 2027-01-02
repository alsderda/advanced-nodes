---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:crafting_card
  title: Crafting Card
categories:
  - advanced_nodes_cards
description: runs processing recipes on one machine
item_ids:
- advanced_nodes:crafting_card
- advanced_nodes:advanced_crafting_card
---

# Crafting Card

<ItemImage id="advanced_nodes:crafting_card" scale="4" />

1. Put the card in an [Advanced Node](./advanced_node.md) facing the machine.
2. Right-click the card and tick its [processing recipes](../items-blocks/recipe_sets.md#processing-set).

The machine runs one recipe at a time. Items and fluids enter and leave through the same face.
No Handler or Storage Card required.

Missing a recipe? Check whether another card, Handler or script already runs it. Hover over a red **!** for errors.

<Recipe id="advanced_nodes:crafting_card" />

## Advanced Crafting Card

<ItemImage id="advanced_nodes:advanced_crafting_card" scale="4" />

Set **Insert** and **Extract** separately with the buttons to the left of the window. For a furnace above the node, set **Insert** to **Up** and leave **Extract** unchanged.

Choose **By label** to run all recipes with a [label](./advanced_processing_set.md#recipe-labels). The card skips recipes assigned by name elsewhere.

Turn on **Parallel** to run several recipes at once. If crafts then fail while the machine is still busy with other crafts,
turn on **Shared Timeout** too. Crafts sent from then on only time out once the machine makes nothing at all.

Set **Refill** to **When Half Empty** or **Continuously** if machines that work on several batches at once run partly idle
during large orders.

Copying to a regular card keeps only individually selected recipes.

<Recipe id="advanced_nodes:advanced_crafting_card" />
