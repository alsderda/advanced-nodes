---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_transfer_card
  title: Advanced Transfer Card
categories:
  - advanced_nodes_cards
description: moves or stocks items and fluids
item_ids:
- advanced_nodes:advanced_transfer_card
---

# Advanced Transfer Card

<ItemImage id="advanced_nodes:advanced_transfer_card" scale="4" />

Install in an [Advanced Node](./advanced_node.md) facing the inventory or tank. Enable fluids on the left for tanks.

- **Insert** fills the block with matches.
- **Extract** sends matches to storage. Without rules it takes everything. **Round-robin** spreads deliveries across Storage Cards.
- **Stock** tops up each rule to its **Amount**. Matching variants count together. Use mB for fluids.

## Rules

Use [Storage Card rules](../items-blocks/storage_card.md#rules) or click **Auto-detect** to scan the block once.
New stock targets start at 1. Use the bucket button to select the fluid inside.

**Keep** reserves network stock. The first matching reserve applies.
With only **Except** rules, Extract takes everything else. Insert and Stock stop.

## Crafting

Insert and Stock can craft specific items or fluids. Tags and patterns use storage only.

- **Craft missing** uses stock above **Keep** first.
- **Always craft** leaves existing stock alone.

Leave room for the whole result. Open the installed card to check stalled orders.

## Recipe

<Recipe id="advanced_nodes:advanced_transfer_card" />
