---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_terminal
  title: Advanced Terminals
categories:
  - advanced_nodes_terminals
description: saves recipes to the network
item_ids:
- advanced_nodes:advanced_terminal
- advanced_nodes:advanced_wireless_terminal
---

# Advanced Terminals

<BlockImage id="advanced_nodes:advanced_terminal" scale="4" p:facing="south" />
<ItemImage id="advanced_nodes:advanced_wireless_terminal" scale="2" />

Use either terminal to save recipes. Press **+** in JEI to fill the right tab, even if you're missing ingredients.

## Crafting

1. Put a blank <ItemLink id="instruction_set" /> in your inventory or network.
2. Fill the grid by hand or from JEI.
3. Click the checkmark to save to [Advanced Instruction Storage](./advanced_instruction_storage.md).

Items stay in the grid. Ghosts turn red for missing ingredients. Ctrl-click **+** in JEI to order them.
Click the result to craft from storage. Put renamed or enchanted items in the grid yourself.

## Processing

1. Have a blank [Advanced Processing Set](./advanced_processing_set.md) ready.
2. Fill **Processing** from JEI or by hand. Use the name tag to add a label.
3. Click the checkmark to save to [Advanced Processing Storage](./advanced_processing_storage.md).

Both storage blocks need a free slot for new recipes.

### Editing slots

Use up to 27 inputs and 9 outputs. Click with an item or drag from JEI. Click empty-handed to clear.

- Right-click to add one, or subtract one with an empty hand.
- Right-click with a bucket to add fluid.
- Scroll to adjust amounts. For fluids, each step is 100 mB, 10 with Shift, 1 with Ctrl or 10,000 with both.
- Middle-click a chance output to mark it optional.
- Scroll outside the slots for more rows.

## Recipe settings

Before saving on either tab, choose which [ingredients](../items-blocks/recipe_sets.md) to accept.

- **Substitutions** allows substitutes from the same tag. For processing, import alternatives from JEI.
- **Metadata** defaults to **Exact**. Choose **Any** to allow named or enchanted items.

Saving again updates the settings. Processing recipes with different **Substitutions** stay separate.

## Shortcuts

- Hover over a ghost and press **A** to bookmark, **R** for recipes or **U** for uses. Click outside text fields first.
- Right-click network storage with a filled bucket to empty it into a tank.

## Recipes

<Recipe id="advanced_nodes:advanced_terminal" />
<Recipe id="advanced_nodes:advanced_wireless_terminal" />

Craft a <ItemLink id="portable_inventory_terminal" /> with an [Advanced Upgrade Kit](./advanced_upgrade.md) to keep its crystal.
