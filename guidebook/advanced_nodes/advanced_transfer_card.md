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

Put the card in an [Advanced Node](./advanced_node.md) facing an inventory or tank.
Right-click to configure. Enable fluids on the left for tanks.

## Modes

- **Insert** fills the block with matching items or fluids.
- **Extract** sends matches to storage. Without rules it takes everything. **Round-robin** spreads deliveries across Storage Cards.
- **Stock** tops up each rule to its **Amount**. A target of 64 logs counts all matching logs together. Use mB for fluids.

## Rules

Click **+ Add rule**, Shift-click an item or drag from JEI. Click a rule to edit it.
For buckets, switch to the contents with the button beside the bucket.

**Auto-detect** scans the attached block once for missing rules. Check variants and adjust new stock amounts from 1.
Each card holds 512 rules.

| Rule                   | What it matches                      |
| ---------------------- | ------------------------------------ |
| `minecraft:iron_ingot` | one item                             |
| `#minecraft:logs`      | all items with this tag              |
| `minecraft:*`          | everything from a mod                |
| `/^.*_ore$/`           | everything that matches a regex      |
| `$fluid:minecraft:lava` | one fluid                          |
| `$fluid:*`             | all fluids                           |


- **#** selects a tag. **Except** excludes matches. With only exclusions, Extract takes everything else and the other modes stop.
- **Exact data** matches one variant. **Ignore** skips selected details. Filter enchanted, damaged or renamed items separately.
- **Keep** reserves stock across all matches in the network. The first matching reserve applies.
- **Amount** sets the stock target or craft size.

Copy settings with a <ItemLink id="card_programmer" />. Craft the card alone or sneak and right-click to reset.

## Crafting

Insert and Stock can order single items or fluids. Tags and patterns use storage only.

- **Don't craft** uses storage only.
- **Craft missing** uses stock above **Keep** first.
- **Always craft** orders everything and ignores **Keep**.

Leave room for the whole result in the block. Crafts pass through network storage.
Open the card in its node to check stalled orders.

## Other settings

Check **Channel**, **Side** and **Redstone** if nothing moves. The card ignores Storage Cards on its target.
**Ticks** sets the interval. Each run moves up to 8,192 items and 8,192 buckets.
If one item keeps the card busy, give others their own card.

## Recipe

<Recipe id="advanced_nodes:advanced_transfer_card" />
