---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_processing_set
  title: Advanced Processing Set
categories:
  - advanced_nodes_autocrafting
description: labels processing recipes
item_ids:
- advanced_nodes:advanced_processing_set
---

# Advanced Processing Set

<ItemImage id="advanced_nodes:advanced_processing_set" scale="2" />

Edit it like a [Processing Set](../items-blocks/recipe_sets.md#processing-set).

## Recipe labels

1. Right-click the set. Enter a **Label** like `smelting` or pick a suggestion.
2. Press **+** and put the set in [Advanced Processing Storage](./advanced_processing_storage.md).
3. Pick that label on an [Advanced Handler](./advanced_multi_processing_handler.md) to run all matching recipes.

Use letters, numbers, `_` or `-`. Labels save in lowercase. A **?** means network suggestions are unavailable.

Scripts can use [`network:recipes():label("smelting")`](../lua-api/network.md#recipes).

## Clearing a set

- Right-click **Label** to remove just the label.
- Craft with paper to keep the recipe on a regular set.
- Craft the set alone to erase it. Sneak and right-click to erase the whole stack.

## Recipe

**Use blank sets.** Crafting makes eight blank sets and erases existing recipes.

<Recipe id="advanced_nodes:advanced_processing_set" />
