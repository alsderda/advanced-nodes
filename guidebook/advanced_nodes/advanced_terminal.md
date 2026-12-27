---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_terminal
  title: Advanced Terminals
categories:
  - advanced_nodes_terminals
description: Inventory Terminals that can save recipes to the network
item_ids:
- advanced_nodes:advanced_terminal
- advanced_nodes:advanced_wireless_terminal
---

# Advanced Terminals

<BlockImage id="advanced_nodes:advanced_terminal" scale="4" p:facing="south" />
<ItemImage id="advanced_nodes:advanced_wireless_terminal" scale="2" />

Terminals that can also save crafting and processing recipes to the network:

- The **Advanced Terminal** is based on the <ItemLink id="inventory_terminal" />.
- The **Advanced Wireless Terminal** is based on the
  <ItemLink id="portable_inventory_terminal" />.

The extra buttons are to the right of the crafting grid.

Press **+** in JEI from either tab. Crafting recipes open **Crafting** and machine recipes open
**Processing**. If several items fit a slot, the terminal prefers one your network can make. When JEI cycles through different outputs, Processing keeps the inputs shown with that output.

Hover over a ghost item in either grid to use JEI shortcuts. By default, **A** bookmarks it,
**R** shows recipes and **U** shows uses. Click outside the search or label field first if you are typing.

## Saving a crafting recipe

You need a blank <ItemLink id="instruction_set" />, in your inventory or on the network, and an
[Advanced Instruction Storage](./advanced_instruction_storage.md) with a free slot.

1. Put the recipe in the crafting grid, or press **+** on it in JEI.
2. Set [Substitutions and Metadata](#substitutions-and-metadata) if you need to.
3. Click the checkmark.

The recipe is now on your network. The items stay in the grid.

### Missing items

When you press **+** in JEI, see-through items show what is missing. You can already save the recipe, even
if you have none of its items.

A red background means that your network doesn't have the item. Once it has all of them, for example because you
ordered them with Ctrl and **+**, the result gets its full color. Click it to craft: the missing items are then taken
straight from storage. The recipe stays, so you can craft it again. What is left over, such as empty
buckets, goes to storage.

Crafting never takes enchanted, renamed or otherwise changed items for a see-through one. Put one in the grid
yourself if you want to use it.

Click a see-through item to remove it, or put an item of your own in its place.

## Saving a processing recipe

You need a blank [Advanced Processing Set](./advanced_processing_set.md), and an
[Advanced Processing Storage](./advanced_processing_storage.md) with a free slot.

1. Press **+** on a machine recipe in JEI, or open **Processing** and fill the slots yourself.
2. Set [Substitutions and Metadata](#substitutions-and-metadata) if you need to.
3. If you want a [recipe label](./advanced_processing_set.md#recipe-labels), set it with the name tag
   button.
4. Click the checkmark.

A recipe can have up to 27 inputs and nine outputs. If the network already has the same recipe,
it isn't saved again. With and without Substitutions counts as two recipes.

### Filling the slots yourself

The slots only show what the recipe needs, so your items aren't used up.

- **Set an item**: click a slot with it, or drag it in from JEI.
- **Add one more**: right-click with the item.
- **Take one away**: right-click with an empty hand.
- **Clear a slot**: click it with an empty hand.
- **Add a bucket of fluid**: right-click with a filled bucket.
- **Change the amount**: scroll over the slot. Fluids change by 100 mB, or by 10 with Shift, 1 with
  Ctrl and 10,000 with both.
- **Mark an output as optional**: middle-click it. Use this for outputs you only get sometimes.
- **See more rows**: scroll outside the slots, or drag the scroll bar.

## Substitutions and Metadata

These two buttons are on both tabs and apply to the recipe you save next. If the network already has the same recipe
with other settings, saving changes them there. Only a processing recipe with other Substitutions is saved as a new one. They work as on a
[recipe set](../items-blocks/recipe_sets.md) itself:

- **Substitutions**: when on, the recipe takes any item of a tag, such as any planks. On the **Processing** tab
  this only works for slots that **+** in JEI filled with a tag.
- **Metadata**: **Exact** leaves enchanted, renamed or otherwise changed items alone. **Any** takes them too.

## Emptying buckets

Right-click the network's items with a filled bucket to empty it into your network's tanks.

## Recipes

<Recipe id="advanced_nodes:advanced_terminal" />
<Recipe id="advanced_nodes:advanced_wireless_terminal" />

You can also turn a <ItemLink id="portable_inventory_terminal" /> into the advanced one by crafting it
with an [Advanced Upgrade Kit](./advanced_upgrade.md). The crystal inside stays.
