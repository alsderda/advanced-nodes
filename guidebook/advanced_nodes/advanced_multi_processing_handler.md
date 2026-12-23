---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_multi_processing_handler
  title: Advanced Multi-Processing Handler
categories:
  - advanced_nodes_autocrafting
description: picks its recipes by tag and shares crafts between machines
item_ids:
- advanced_nodes:advanced_multi_processing_handler
---

# Advanced Multi-Processing Handler

<BlockImage id="advanced_nodes:advanced_multi_processing_handler" scale="4" p:facing="south" />

A <ItemLink id="multi_processing_handler" /> that can also pick its recipes by tag, and gives you
more control over how crafts are spread across your machines.

## Choosing recipes

The button beside the search box switches between two modes:

- **Recipes**: tick each recipe yourself, like on the normal Handler.
- **Tags**: pick a [recipe tag](./advanced_processing_set.md#recipe-tags), and the Handler takes
  every recipe that has it.

The Handler remembers your choice in both modes, but only the mode you're in is used.

## Tags mode

Tags save you from ticking recipes one by one. Tag all your smelting recipes `smelting`, pick that
tag here, and any smelting recipe you add later works right away.

The recipes have to be in [Advanced Processing Storage](./advanced_processing_storage.md). Each
Handler can use one tag. To change it, click the selected tag.

> **Why is a tag greyed out?** Either another Handler already uses it, or one of its recipes is
> already handled by another Handler or a script.

## Distributed

With **Distributed** on, a big craft is shared between your machines. If you smelt 40 items with
eight furnaces, each furnace gets five. The furnaces need the same priority for an even split.

With it off, the Handler fills one machine before it moves on to the next, starting with one that
isn't busy.

## Parallel

**Parallel** sets how many recipes can run at the same time:

- **Off**: one recipe at a time. The others wait.
- **Per Input Card**: one recipe for each input card, so three cards can run three different
  recipes without mixing their ingredients.
- **On**: no limit. Recipes go wherever there is room.

With **Per Input Card**, each craft stays on its own card, so **Distributed** can't share it between
machines. If a recipe needs a separate card for each ingredient, it uses all of those cards.

> **Tip:** To run several recipes of the same craft at once, the
> [Crafting CPU](../items-blocks/crafting_cpu.md) needs Co-Processors.

## Fluids

Recipes can also use and make [fluids](./advanced_processing_set.md#fluids). Set up tanks the same
way as other machines: put an input card on a tank the Handler should fill, and an output card on a
tank it should empty.

## Recipe

<Recipe id="advanced_nodes:advanced_multi_processing_handler" />
