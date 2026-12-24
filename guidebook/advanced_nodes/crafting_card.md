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
2. Right-click the card and tick the recipes the machine should make.

When a craft needs one of those recipes, the card puts the ingredients into the machine and takes
the result out again. If there are several recipes, they take turns.

The list shows the Processing Sets on the node's network. Recipes can also use
[fluids](../nodeworks-mechanics/autocrafting.md#crafting-with-fluids) if the machine accepts them from that side.

> **Why is a recipe greyed out?** Something else on the network already handles it, such as a
> script, a Processing Handler or another card.

The card has no channel to set. It works on its machine directly, without Storage Cards that a
channel could choose between.

The card puts items in and takes them out through the same side of the machine. That doesn't work
for every machine. A furnace, for example, needs the Advanced Crafting Card.

> **Tip:** If a card isn't working, open its settings to see why. To clear the settings, sneak and
> use the card in your hand.

<Recipe id="advanced_nodes:crafting_card" />

To give several cards the same recipes, use a <ItemLink id="card_programmer" />. On one network, only
one card can handle a recipe, so this is for machines on different networks.

## Advanced Crafting Card

<ItemImage id="advanced_nodes:advanced_crafting_card" scale="4" />

Works like the Crafting Card, with more options.

**Different sides.** Choose where ingredients go in with **Insert** and where results come out
with **Extract**. For a furnace on top of the node, set Insert to **Up** and leave Extract as it is.

**Recipes by tag.** Switch to **By tag** and pick a
[recipe tag](./advanced_processing_set.md#recipe-tags). The card then handles every recipe with that
tag, including ones you add later. It skips recipes that were picked by name somewhere else.

A Card Programmer can also copy its settings to a plain Crafting Card. That only takes the recipes
picked by name, and a red message tells you what was left out.

<Recipe id="advanced_nodes:advanced_crafting_card" />
