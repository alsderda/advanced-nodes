---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:crafting_card
  title: Crafting Card
categories:
  - advanced_nodes_cards
description: a Processing Handler and its machine's cards in one card
item_ids:
- advanced_nodes:crafting_card
- advanced_nodes:advanced_crafting_card
---

# Crafting Card

<ItemImage id="advanced_nodes:crafting_card" scale="4" />

Runs Processing Sets on one machine, with no Processing Handler, second network or extra
Storage Cards. Put it in an [Advanced Node](./advanced_node.md), on the side facing the
machine, then right-click it there and tick the recipes the machine makes.

When a craft needs one of them, the card puts the inputs in through the side of the machine
it touches, and takes the outputs out through the same side. Several recipes take turns. Recipes can use and
make [fluids](./advanced_processing_set.md#fluids), if that side of the machine takes them.

The list shows the Processing Sets on the node's own network. A recipe can have one handler
on a network, so one that a script, a Processing Handler or another card has is greyed out.

A furnace doesn't give its output through its top or its input through its bottom. For such
machines use the Advanced card.

<Recipe id="advanced_nodes:crafting_card" />

## Advanced Crafting Card

<ItemImage id="advanced_nodes:advanced_crafting_card" scale="4" />

- **Insert** and **Extract** each pick a side of the machine. For a furnace above the node,
  set Insert to **Up** and leave Extract alone.
- **By tag** handles every recipe with one tag, including ones added later. The tag comes from
  an [Advanced Processing Set](./advanced_processing_set.md). A recipe that something else
  handles by name stays there.

<Recipe id="advanced_nodes:advanced_crafting_card" />

If something keeps a card from working, its settings show what. Sneak and use a card to
clear its settings.
