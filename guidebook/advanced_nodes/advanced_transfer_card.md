---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_transfer_card
  title: Advanced Transfer Card
categories:
  - advanced_nodes_cards
description: an Import Chest, an Export Chest and a stock keeper in one card
item_ids:
- advanced_nodes:advanced_transfer_card
---

# Advanced Transfer Card

<ItemImage id="advanced_nodes:advanced_transfer_card" scale="4" />

Moves items and fluids between a block and the network's Storage Cards. It only fits in an
[Advanced Node](./advanced_node.md), on the side facing the block. Right-click it there, or
use it in your hand, to set it up. Sneak and use it to clear its settings.

- **Insert** works like an <ItemLink id="export_chest" />: it puts what the rules match into the
  block, as much as fits.
- **Extract** works like an <ItemLink id="import_chest" />, but takes from the block itself. With
  no rules it takes everything that is turned on. **Round-robin** spreads each stack over the
  Storage Cards.
- **Stock** keeps an amount of each rule in the block. It never takes items out.

The buttons at the left of the window turn **items** and **fluids** on or off. A new card moves only
items. Rules for something that is off stay on the list, greyed out, and do
nothing, so you can set up a card before you turn it on.

The list takes up to 32 rules, the same as the chests: an item id, an item tag such as
`#minecraft:logs`, everything from a mod such as `minecraft:*`, or a regex. Click **+ Add rule**
and type, or put an item on the list from your hand, from JEI, or by shift-clicking it in your
inventory. The field suggests tags as you type, and for an item it suggests that item's tags. An
item without special data also matches ones that have some, such as damaged tools.

For a bucket, the button next to it switches the rule to the fluid inside. The card then moves the
fluid itself between the block's tank and tanks with a Storage Card, up to 9 buckets a run. The same
button switches back to the bucket, if the fluid has one. You can also drag a fluid from JEI or type
a rule for fluids: `$fluid:` and then an id, tag or pattern, such as `$fluid:minecraft:lava` or
`$fluid:*`.

In Stock each rule has its amount, for fluids in mB. A bucket is 1000 mB. A tag counts all
its items together, so 64 of `#minecraft:logs` can be any mix of logs.

For Insert and Stock, the button right of the modes sets whether items and fluids are crafted:

- **Don't craft** only uses what is in storage.
- **Craft missing** uses storage, and orders what it lacks from a Crafting CPU.
- **Always craft** orders everything. What is in storage already stays there.

Insert orders the set amount at a time, Stock orders what the block lacks, both only when the
block has room for all of it. The result goes into storage first, and the card brings it over on
its next run. Tags and patterns are never crafted, only taken from storage, so the list greys
them out a little while crafting is on.

The strip above the list has, from the left:

- the channel, which limits the Storage Cards the card uses. With none set it uses all of them.
- the side of the block to use, such as the bottom of a furnace.
- redstone: ignored, only without a signal, or only with one. The signal goes to the node.
- the ticks between runs. A card with nothing to do waits up to four times as long.

The card never uses a Storage Card on the same block. If a craft can't start, its settings in
the Advanced Node show why.

<Recipe id="advanced_nodes:advanced_transfer_card" />
