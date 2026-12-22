---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_transfer_card
  title: Advanced Transfer Card
description: an Import Chest, an Export Chest and a stock keeper in one card
item_ids:
- advanced_nodes:advanced_transfer_card
---

# Advanced Transfer Card

<ItemImage id="advanced_nodes:advanced_transfer_card" scale="4" />

Moves items between a block and the network's Storage Cards. It only fits in an
[Advanced Node](./advanced_node.md), on the side facing the block. Right-click it there, or
use it in your hand, to set it up. Sneak and use it to clear its settings.

- **Insert** puts the items you list into the block, as many as fit.
- **Extract** takes items out of the block. With no items listed it takes everything.
- **Stock** keeps an amount of each listed item in the block. It never takes items out.

For Insert and Stock, the button below the modes chooses where items come from. **Only from
storage** uses what the network has. **Storage, craft what is missing** also orders the rest
from a Crafting CPU. Insert orders the set amount at a time, Stock orders what it lacks. The
result goes into storage first, and the card brings it over on its next run.

Click a slot with an item, or shift-click an item in your inventory, to list it. Click it
again to edit its amount, or scroll over it. Right-click removes it. An item without special
data also matches ones that have some, such as damaged tools.

- **Channel** limits which Storage Cards the card uses. With none set it uses all of them.
- **Block side** picks another side of the block, such as the bottom of a furnace.
- **Every** sets the ticks between runs. A card with nothing to do waits up to four times as long.

The card never uses a Storage Card on the same block. If a craft can't start, its settings in
the Advanced Node show why.

It moves items only. For fluids, use a <ItemLink id="transfer_card" />.

<Recipe id="advanced_nodes:advanced_transfer_card" />
