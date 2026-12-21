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

## Distributed

Leave **Distributed** on to share a craft across machines. Eight equal-priority
furnaces can smelt 40 batches, five each. Each batch stays together.

Turn it off to fill one machine at a time, starting with an idle one.
Enable **Parallel** too if you want a second machine to run a different recipe
at the same time.

<Recipe id="advanced_nodes:advanced_multi_processing_handler" />
