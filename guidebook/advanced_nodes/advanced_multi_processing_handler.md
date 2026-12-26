---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_multi_processing_handler
  title: Advanced Multi-Processing Handler
categories:
  - advanced_nodes_autocrafting
description: selects recipes by label and lets you choose how to distribute batches between machines
item_ids:
- advanced_nodes:advanced_multi_processing_handler
---

# Advanced Multi-Processing Handler

<BlockImage id="advanced_nodes:advanced_multi_processing_handler" scale="4" p:facing="south" />

A <ItemLink id="multi_processing_handler" /> that can also select recipes by label. It has extra
settings for how batches are distributed and how many recipes run in parallel.

## Choosing recipes

The button beside the search box switches between two modes:

- **Recipes**: tick each recipe yourself, like on the normal Handler.
- **Labels**: pick a [recipe label](./advanced_processing_set.md#recipe-labels), and the Handler takes
  every recipe that has it.

The Handler remembers your choice in both modes, but only the mode you're in is used.

## Labels mode

The Handler takes every recipe with the selected label, including ones you add later. With the label
`smelting` on all your smelting recipes, one Handler can run all of them.

The recipes have to be in [Advanced Processing Storage](./advanced_processing_storage.md). Each
Handler can use one label. To change it, click the selected label.

> **Why is a label or recipe missing?** Something else on the network already handles it, such as
> another Handler, a Crafting Card or a script. Untick it there first.

## Distributed

With **Distributed** on, crafting batches are distributed between machines. 40 batches of a smelting
recipe across eight furnaces means five batches per furnace, if all of them have the same priority. A
single batch is never split.

With it off, the Handler fills one machine before it moves on to the next, starting with one that
isn't busy. The other Handlers always fill one machine after the other.

**Distributed** only works with [Work in Batches](../items-blocks/processing_handler.md#work-in-batches)
on. On this Handler it starts on, also if you placed it before the setting existed.

## Parallel

**Parallel** sets how many recipes can run at the same time:

- **Off**: one recipe at a time. The others wait.
- **Per Input Card**: one recipe for each input card, so three cards can run three different
  recipes without mixing their ingredients.
- **On**: no limit. Recipes go wherever there is room.

With **Per Input Card**, each craft stays on its own card, so its batches aren't distributed, even with
**Distributed** on. If a recipe needs a separate card for each ingredient, it uses all of those cards.

> **Tip:** To run several recipes of the same craft at once, the
> [Crafting CPU](../items-blocks/crafting_cpu.md) needs Co-Processors.

## Fluids

Recipes can also use and make [fluids](../nodeworks-mechanics/autocrafting.md#crafting-with-fluids). Set up tanks the same
way as other machines: put an input card on a tank the Handler should fill, and an output card on a
tank it should empty.

## Recipe

<Recipe id="advanced_nodes:advanced_multi_processing_handler" />
