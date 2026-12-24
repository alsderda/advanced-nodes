---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:crafting_card
  title: Crafting Card
categories:
  - advanced_nodes_cards
description: runs recipes on one machine without a Processing Handler
item_ids:
- advanced_nodes:crafting_card
- advanced_nodes:advanced_crafting_card
---

# Crafting Card

<ItemImage id="advanced_nodes:crafting_card" scale="4" />

The Crafting Card runs [Processing Set](../items-blocks/recipe_sets.md#processing-set) recipes on
one machine without a <ItemLink id="processing_handler" />. You don't need a separate network or
Storage Cards for the machine.

1. Put the card in an [Advanced Node](./advanced_node.md), on the side that faces the machine.
2. Right-click the card there and tick the recipes the machine should make.

When a craft needs one of those recipes, the card puts the ingredients into the machine and takes
the result out again. If there are several recipes, they take turns.

The list shows the Processing Sets on the node's network. Recipes can also use
[fluids](../nodeworks-mechanics/autocrafting.md#crafting-with-fluids) if the machine accepts them from that side.

> **Why is a recipe missing?** Something else on the network already handles it, such as a
> script, a Processing Handler or another card. Untick it there first.

The card has no channel to set. It works on its machine directly, without Storage Cards that a
channel could choose between.

The card puts items in and takes them out through the same side of the machine. That doesn't work
for every machine. A furnace, for example, needs the Advanced Crafting Card.

> **Tip:** A card that isn't working has a red exclamation mark in the node. Hover over it to see why.

You can also set the card up in your hand: right-click with it. The list then comes from the network
your <ItemLink id="portable_inventory_terminal" /> is linked to, or else from the closest one.

To clear the settings, put the card in a crafting grid, or sneak and right-click with it. The
<ItemLink id="card_programmer" /> copies them to other cards of the same kind.

<Recipe id="advanced_nodes:crafting_card" />

## Advanced Crafting Card

<ItemImage id="advanced_nodes:advanced_crafting_card" scale="4" />

Works like the Crafting Card, with more options.

**Different sides.** Choose where ingredients go in with **Insert** and where results come out
with **Extract**. For a furnace on top of the node, set Insert to **Up** and leave Extract as it is.

**Recipes by label.** Switch to **By label** and pick a
[recipe label](./advanced_processing_set.md#recipe-labels). The card then handles every recipe with that
label, including ones you add later. Labels another card or Handler uses aren't listed. It skips recipes that were picked by name somewhere else.

The Card Programmer can also copy its settings to a plain Crafting Card. That only takes the recipes
picked by name, and a red message tells you what was left out.

<Recipe id="advanced_nodes:advanced_crafting_card" />
