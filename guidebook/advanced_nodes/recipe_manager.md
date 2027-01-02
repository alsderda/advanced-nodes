---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:recipe_manager
  title: Recipe Manager
categories:
  - advanced_nodes_autocrafting
description: lists and edits all stored recipes
item_ids:
- advanced_nodes:recipe_manager
---

# Recipe Manager

<BlockImage id="advanced_nodes:recipe_manager" scale="4" p:facing="north" />

Shows every [Instruction Set and Processing Set](../items-blocks/recipe_sets.md) stored on the network, each on its own tab.
Requires a <ItemLink id="network_controller" />.

## Editing recipes

- Every slot is what one recipe makes. Click it to see and edit the recipe. Close the editor
  to save it and come back.
- Shift-click a recipe to take its set out of storage.
- JEI's **+** fills in ingredients the network can craft where a recipe gives a choice.
- Hover over a recipe to see its pattern and which storage it is in.

After you edit a processing recipe, tick it again on machines that pick their recipes one by one.
Machines set to **By label** keep it.

## Renaming labels

Processing Sets are grouped by [label](./advanced_processing_set.md#recipe-labels). Click a label to close or open its group,
or Shift-click it for all groups.

Click **Rename** to change the label on all its recipes. Handlers and Crafting Cards on the network that use the label
change with them. Change the label in your scripts yourself.

Entering a label that exists joins both groups. If a machine already runs that label, machines with the old one
keep it and need a new label.

## Recipe

<Recipe id="advanced_nodes:recipe_manager" />
