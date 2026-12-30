---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:stock_manager
  title: Stock Manager
categories:
  - advanced_nodes_autocrafting
description: autocrafts items and fluids for storage
item_ids:
- advanced_nodes:stock_manager
---

# Stock Manager

<BlockImage id="advanced_nodes:stock_manager" scale="4" p:facing="south" />

Requires a <ItemLink id="network_controller" />, a [Crafting CPU](../items-blocks/crafting_cpu.md) and recipes.

## Setting up a group

1. Click **+ Group** and name it.
2. Set **Keep** to the amount you want on hand and **Batch** to the amount to craft at once.
3. Double-click items to add them or click **Add matches** for all search results.

With **Keep** at 10 and **Batch** at 4, dropping to 9 starts a craft that brings you to 13.
For fluids, enter both amounts in buckets.

## Managing groups

- Each item can belong to one group. Click **G** to include grouped items in searches.
- Alt-click an item for a single order.
- Set **Max CPUs** to limit how many batches run at once. Turning a group off lets current crafts finish.
- Use the color button to count and store results on one channel for all groups.
  Ingredients still come from the whole network.

## Stalled orders

Open a red group and hover over the affected item. Check storage space.

## Recipe

<Recipe id="advanced_nodes:stock_manager" />
