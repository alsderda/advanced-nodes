---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_processing_set
  title: Advanced Processing Set
description: a Processing Set with a recipe tag
item_ids:
- advanced_nodes:advanced_processing_set
---

# Advanced Processing Set

<ItemImage id="advanced_nodes:advanced_processing_set" scale="2" />

An ordinary <ItemLink id="processing_set" /> that can also carry one **recipe tag**,
a word such as `smelting` that groups it with other recipes. An
[Advanced Multi-Processing Handler](./advanced_multi_processing_handler.md) in Tags
mode handles every Set with its tag.

Use it to edit the recipe as usual. **Sneak + use** opens the tag editor.

<Recipe id="advanced_nodes:advanced_processing_set" />

Craft a Processing Set with a name tag to get an Advanced one. Its recipe is kept.
Craft an Advanced Set with paper to turn it back. The recipe is kept, the tag is not used any more.

## Recipe tags

Tags are your own words, written in lowercase letters, digits, `_` and `-`
(`Smelting` is stored as `smelting`). While you type, the field suggests the
tags already used on a network, so `sm` offers `smelting`. Pick one with the
mouse, the arrow keys and Enter, or Tab. To start a new tag, type it and press **+**.

The suggestions come from the network your
<ItemLink id="portable_inventory_terminal" /> is linked to. Carry one in your
inventory or its Curios slot, with a Link Crystal for a network in range. With
none, a **?** next to the **+** says so, and you can still type any tag.
Tags on Sets in your inventory are suggested too.

The tag editor applies to the whole stack in your hand. **Reset** wipes the recipe and the tag.

Changing a Set's tag doesn't change the recipe, so Handlers bound to the recipe by name keep it.

Tags are only read from Sets in an
[Advanced Processing Storage](./advanced_processing_storage.md). In an ordinary
<ItemLink id="processing_storage" /> the Set works like any other Set and its tag is ignored.
