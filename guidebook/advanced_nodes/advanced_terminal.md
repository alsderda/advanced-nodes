---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_terminal
  title: Advanced Terminals
categories:
  - advanced_nodes_terminals
description: terminals that save recipes straight to your network
item_ids:
- advanced_nodes:advanced_terminal
- advanced_nodes:advanced_wireless_terminal
---

# Advanced Terminals

<BlockImage id="advanced_nodes:advanced_terminal" scale="4" p:facing="south" />
<ItemImage id="advanced_nodes:advanced_wireless_terminal" scale="2" />

Terminals that can save recipes straight to your network, so you don't have to fill in Sets by hand
and carry them to storage. There are two of them:

- The **Advanced Terminal** is a better <ItemLink id="inventory_terminal" />.
- The **Advanced Wireless Terminal** is a better <ItemLink id="portable_inventory_terminal" />.

The extra buttons are to the right of the crafting grid.

## Saving a crafting recipe

You need a blank <ItemLink id="instruction_set" />, in your inventory or on the network, and an
[Advanced Instruction Storage](./advanced_instruction_storage.md) with a free slot.

1. Put the recipe in the crafting grid.
2. Click the checkmark.

The recipe is now on your network. The items stay in the grid.

## Saving a processing recipe

You need a blank [Advanced Processing Set](./advanced_processing_set.md), and an
[Advanced Processing Storage](./advanced_processing_storage.md) with a free slot.

1. Click the **Processing** tab. The grid now has slots for inputs and outputs.
2. Press **+** on a recipe in JEI to fill the slots, or fill them yourself.
3. If you want a [recipe tag](./advanced_processing_set.md#recipe-tags), set it with the name tag
   button.
4. Click the checkmark.

A recipe can have up to 27 inputs and nine outputs. If the network already has the same recipe,
it isn't saved again.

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

## Emptying buckets

Right-click the network's items with a filled bucket to empty it into your network's tanks.

## Recipes

<Recipe id="advanced_nodes:advanced_terminal" />
<Recipe id="advanced_nodes:advanced_wireless_terminal" />

You can also turn a <ItemLink id="portable_inventory_terminal" /> into the advanced one by crafting it
with an [Advanced Upgrade Kit](./advanced_upgrade.md). The crystal inside stays.
