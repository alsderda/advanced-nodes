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

Put the card in an [Advanced Node](./advanced_node.md) facing the inventory or tank. For tanks, enable fluid transfer with the button on the left.

- **Insert** moves matching items or fluids from storage into the block.
- **Extract** moves them back to storage. Without rules it takes everything. Enable **Round-robin** to spread them across Storage Cards.
- **Stock** adds only what’s missing. For example, 64 of `#minecraft:logs` can be any mix of logs. Use mB for fluids.

## Rules

Add [rules](../items-blocks/storage_card.md#rules) by hand or click **Auto-detect** to add rules for the block’s contents.
In **Stock** mode, each new rule starts at 1. Click the button beside a bucket to move the fluid inside.

Set **Keep** to 16 to leave 16 in network storage. If several rules reserve the same item, the first one counts.
With only **Except** rules, Extract takes everything else. Insert and Stock stop.

## Crafting

Insert and Stock can craft specific items or fluids. Tags and patterns use storage only.

- **Craft missing** uses stock above **Keep**, then crafts the rest.
- **Always craft** orders the full amount.

Leave room for the whole result. Open the installed card to check stalled orders.

## Recipe

<Recipe id="advanced_nodes:advanced_transfer_card" />
