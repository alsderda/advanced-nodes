---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_processing_set
  title: Advanced Processing Set
categories:
  - advanced_nodes_autocrafting
description: a Processing Set you can put a tag on
item_ids:
- advanced_nodes:advanced_processing_set
---

# Advanced Processing Set

<ItemImage id="advanced_nodes:advanced_processing_set" scale="2" />

A <ItemLink id="processing_set" /> you can put a tag on. An
[Advanced Multi-Processing Handler](./advanced_multi_processing_handler.md) can then take every
recipe with that tag, so you don't have to pick them one by one.

You edit the recipe the same way as on a normal Processing Set.

## Recipe tags

1. Right-click the Set to open it.
2. Type a name such as `smelting` in the **Tag** field, or pick a suggestion.
3. Press **+**.
4. Put the Set in [Advanced Processing Storage](./advanced_processing_storage.md). Normal
   Processing Storage ignores tags.

Tags can contain letters, numbers, `_` and `-`, and are always saved in lowercase.

The suggestions come from the Sets you carry and from the network your
<ItemLink id="portable_inventory_terminal" /> is linked to. If you see a **?**, that network can't be
reached right now. You can still type a tag yourself.

### Removing a tag

- **Only the tag**: right-click the **Tag** field.
- **The tag and the recipe**: sneak and use the Set. This clears the whole stack in your hand.
- **Turn it back into a normal Set**: craft it with paper. The recipe stays.

## Fluids

Both normal and Advanced Processing Sets can use fluids as inputs and outputs. Right-click a slot
with a filled bucket to add its fluid, or press **+** in JEI. Amounts are in mB, and one bucket is 1000 mB.

The Crafting CPU takes the fluid from your network's tanks, which are the tanks with a Storage Card
on them. Fluids that a machine makes go back into those tanks. If they are all full, the fluid waits
in the CPU until there is room.

In the CPU's buffer, a bucket of fluid takes up as much space as one item. Part of a bucket
counts as a full one.

You can order fluids just like items, from a terminal, a [Stock Manager](./stock_manager.md), an
[Advanced Transfer Card](./advanced_transfer_card.md) or an
[Advanced Storage Meter](./advanced_storage_meter.md).

### Accepting different fluids

- **Substitutions**: if JEI shows several fluids for an input, **+** remembers all of them and
  the recipe can use any one.
- **Metadata: Any**: the recipe accepts every version of a fluid, for example any kind of potion.

A single recipe never mixes different fluids.

## Recipe

This makes eight Advanced Processing Sets at once.

> **Careful:** The new Sets are always blank. Use blank Processing Sets, because any recipe on them is
> lost.

<Recipe id="advanced_nodes:advanced_processing_set" />
