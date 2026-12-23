---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_terminal
  title: Advanced Terminals
categories:
  - advanced_nodes_terminals
description: Inventory Terminals that save recipes to the network
item_ids:
- advanced_nodes:advanced_terminal
- advanced_nodes:advanced_wireless_terminal
---

# Advanced Terminals

<BlockImage id="advanced_nodes:advanced_terminal" scale="4" p:facing="south" />
<ItemImage id="advanced_nodes:advanced_wireless_terminal" scale="2" />

The Advanced Terminal is an <ItemLink id="inventory_terminal" /> that also writes
recipes. The Advanced Wireless Terminal does the same for the
<ItemLink id="portable_inventory_terminal" />. The extra buttons sit right of the
crafting grid.

Like in the other terminals, right-clicking the network's items with a filled bucket
empties it into the network's tanks.

## Saving a crafting recipe

1. Put the recipe in the crafting grid.
2. Click the checkmark.

This uses one blank <ItemLink id="instruction_set" /> from your inventory or the
network and stores it in [Advanced Instruction Storage](./advanced_instruction_storage.md).
The items in the grid stay where they are.

## Saving a processing recipe

Click the **Processing** tab. The crafting grid becomes up to 27 inputs and nine outputs
that only show items and fluids, three rows at a time:

- Click with an item to set it, right-click to add one
- Right-click with a filled bucket to enter its fluid, again to add another bucket
- Click with an empty hand to clear it, right-click to take one away
- Scroll over an item to change its count, or over a fluid to change it by 100 mB (Shift 10,
  Ctrl 1, both 10,000)
- Scroll anywhere else there, or drag the bar, to reach the other rows
- Middle-click an output the machine only sometimes makes

With JEI, the **+** on any recipe fills the slots. You can also drag items and
fluids from JEI into them. Dropping the same one on a slot again adds to it.

Use the name tag button to set a recipe tag. It suggests the tags already on the network
and on sets you carry. Then click the checkmark. This uses one blank
[Advanced Processing Set](./advanced_processing_set.md) and stores it in
[Advanced Processing Storage](./advanced_processing_storage.md).

A recipe that is already on the network is not saved twice.

<Recipe id="advanced_nodes:advanced_terminal" />
<Recipe id="advanced_nodes:advanced_wireless_terminal" />

You can also craft an [Advanced Upgrade Kit](./advanced_upgrade.md) with a
<ItemLink id="portable_inventory_terminal" />. It keeps its installed crystal.
