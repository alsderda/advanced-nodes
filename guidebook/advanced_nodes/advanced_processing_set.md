---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_processing_set
  title: Advanced Processing Set
categories:
  - advanced_nodes_autocrafting
description: a Processing Set with a recipe label
item_ids:
- advanced_nodes:advanced_processing_set
---

# Advanced Processing Set

<ItemImage id="advanced_nodes:advanced_processing_set" scale="2" />

A <ItemLink id="processing_set" /> you can put a label on. An
[Advanced Multi-Processing Handler](./advanced_multi_processing_handler.md) can then take every
recipe with that label.

You edit the recipe the same way as on a normal [Processing Set](../items-blocks/recipe_sets.md#processing-set).

## Recipe labels

1. Right-click the Set to open it.
2. Type a name such as `smelting` in the **Label** field, or pick a suggestion.
3. Press **+**.
4. Put the Set in [Advanced Processing Storage](./advanced_processing_storage.md). Normal
   Processing Storage ignores labels.

Labels can contain letters, numbers, `_` and `-`, and are always saved in lowercase.

The suggestions come from the Sets you carry and from the network your
<ItemLink id="portable_inventory_terminal" /> is linked to. If you see a **?**, that network can't be
reached right now. You can still type a label yourself.

### In scripts

A script can take every recipe with a label too, with
[`network:recipes():label("smelting")`](../lua-api/network.md#recipes).

### Removing a label

- **Only the label**: right-click the **Label** field.
- **The label and the recipe**: put the Set in a crafting grid. Or sneak and right-click with it, which
  clears the whole stack in your hand.
- **Turn it back into a normal Set**: craft it with paper. The recipe stays.

## Recipe

This makes eight Advanced Processing Sets at once.

> **Careful:** The new Sets are always blank. Use blank Processing Sets, because any recipe on them is
> lost.

<Recipe id="advanced_nodes:advanced_processing_set" />
