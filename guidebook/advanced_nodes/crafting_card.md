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

The card takes turns running recipes. Items and fluids enter and leave through the same face.
No Handler or Storage Card required.

Missing a recipe? Release it from another card, Handler or script. Hover over a red **!** for errors.

Copy settings with a <ItemLink id="card_programmer" />. Craft the card alone or sneak and right-click to reset.

<Recipe id="advanced_nodes:crafting_card" />

## Advanced Crafting Card

<ItemImage id="advanced_nodes:advanced_crafting_card" scale="4" />

Set **Insert** and **Extract** separately. For a furnace above the node, set **Insert** to **Up** and leave **Extract** unchanged.

Choose **By label** to include all recipes with a [label](./advanced_processing_set.md#recipe-labels),
including future ones. Recipes assigned individually elsewhere take precedence.

Copying to a regular card keeps only individually selected recipes.

<Recipe id="advanced_nodes:advanced_crafting_card" />
