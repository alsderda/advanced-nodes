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
2. Set **Keep** to the target per item and **Batch** to the amount per craft. Use buckets for fluids.
3. Double-click or drag in items. **Add matches** adds all current search results.

Below **Keep**, the manager orders full batches until it reaches or exceeds the target.
Changes to amounts or channel take effect after five seconds.

## Managing groups

- Each item belongs to one group. Enable **G** to search groups too.
- Alt-click an item for a single order.
- **Max CPUs** limits simultaneous batches. Disabling a group lets running crafts finish.
- Use the color button to count and store results on one channel for all groups.
  Ingredients still come from the whole network.

## Stalled orders

Open a red group and hover over the affected item. Check storage space.
For a disconnected CPU, reconnect it or cancel the order there.

## Recipe

<Recipe id="advanced_nodes:stock_manager" />
