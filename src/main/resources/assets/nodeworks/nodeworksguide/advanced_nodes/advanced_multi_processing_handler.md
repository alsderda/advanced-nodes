---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_multi_processing_handler
  title: Advanced Multi-Processing Handler
categories:
  - autocrafting
  - requires_controller
description: a Multi-Processing Handler that can route by recipe tag
item_ids:
- advanced_nodes:advanced_multi_processing_handler
---

# Advanced Multi-Processing Handler

<BlockImage id="advanced_nodes:advanced_multi_processing_handler" scale="4" p:facing="south" />

Use **Recipes** to pick individual Sets, or **Tags** to run a whole group.

## Tags mode

Switch to **Tags** beside the search box and pick a [recipe tag](./advanced_processing_set.md#recipe-tags).
The Handler takes matching Sets from [Advanced Processing Storage](./advanced_processing_storage.md),
including any you add later.

Click the selected tag to change it. Switching modes remembers both selections.
Only the active mode runs.

**Greyed out?** Another Handler already owns that tag, or a Handler or script
already runs that recipe by name. Each Handler can use one tag at a time.

## Fluids

Recipes can use and make [fluids](./advanced_processing_set.md#fluids). They go through the same
Storage Cards as items: a tank with an input card is filled, one with an output card is emptied.

## Distributed

Leave **Distributed** on to share a craft across machines. Eight equal-priority
furnaces can smelt 40 batches, five each. Each batch stays together.

Turn it off to fill one machine at a time, starting with an idle one.

## Parallel

Click **Parallel** to choose how many recipes run at once:

- **Off**: one at a time. Other recipes wait.
- **Per Input Card**: one on each input card. Three cards can run three recipes,
  and none of them share a card.
- **On**: no limit. Recipes go wherever there is room.

With **Per Input Card**, a craft stays on one card, so it is not shared across
machines even with **Distributed** on. If each ingredient needs its own card,
the recipe takes one card for each.

A Crafting CPU needs [Co-Processors](../items-blocks/crafting_cpu.md) to run several
recipes of one craft together.

<Recipe id="advanced_nodes:advanced_multi_processing_handler" />
