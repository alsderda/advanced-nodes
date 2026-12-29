---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_transfer_card
  title: Advanced Transfer Card
categories:
  - advanced_nodes_cards
description: can push to, pull from, or keep stock in an inventory or tank
item_ids:
- advanced_nodes:advanced_transfer_card
---

# Advanced Transfer Card

<ItemImage id="advanced_nodes:advanced_transfer_card" scale="4" />

Can push items and fluids from the network into an inventory or tank, pull them out into the network,
or keep a set amount in stock.

Put the card in an [Advanced Node](./advanced_node.md), on the side that faces the block. It doesn't
work in a normal Node. Right-click the card to set it up, in the node or in your hand.

To clear the settings, put the card in a crafting grid, or sneak and right-click with it. The
<ItemLink id="card_programmer" /> copies them to other Advanced Transfer Cards.

## Modes

- **Insert** puts everything that matches your rules into the block, as much as fits. It works like
  an <ItemLink id="export_chest" />.
- **Extract** takes items out of the block and stores them in your network, like an
  <ItemLink id="import_chest" />. Without any rules it takes everything. Turn on **Round-robin** to
  spread the items and fluids evenly across your Storage Cards.
- **Stock** keeps the amount you set in the block. It only adds what's missing and never takes
  anything out.

## Items and fluids

A new card only moves items. The buttons on the left turn items and fluids on or off.

If you turn one off, its rules are greyed out and do nothing until you turn it back on.

## Rules

Rules decide what the card moves. A card can have up to 512. To add one, do any of these:

- Click **+ Add rule**. A menu opens where you type the rule or drop an item in.
- Click the list with an item in your hand.
- Shift-click an item in your inventory.
- Drag an item or a fluid in from JEI.

**Auto-detect** adds a rule for everything that is in the block right now and that no
rule matches yet. It only looks when you click it, and only for items or fluids that are turned on. The card has to be in
the node. Items that stack and have their own data, such as the tiers of some mods' upgrades, get a rule for exactly that
variant. If the block also holds a plain one, only that is added, as its rule matches all variants. Tools and other items
that don't stack always get the plain rule. In **Stock** mode the new rules start with an amount of 1, so set the amounts you want afterwards.

Click a rule in the list to change it. You can type the same rules as on an Export Chest:

| Rule                   | What it matches                      |
| ---------------------- | ------------------------------------ |
| `minecraft:iron_ingot` | one item                             |
| `#minecraft:logs`      | all items with this tag              |
| `minecraft:*`          | everything from a mod                |
| `/^.*_ore$/`           | everything that matches a regex      |
| `$fluid:minecraft:lava` | one fluid                          |
| `$fluid:*`             | all fluids                           |

A rule for a plain item also matches damaged or enchanted ones.

In the menu of a rule you can also set:

- **#**: choose one of the item's tags.
- **Except**: leave this out of what the other rules match. With only exceptions on the list, **Extract** takes
  everything else. **Insert** and **Stock** move nothing.
- **Exact data**: only this variant of the item. **Ignore** skips its durability, enchantments, name or anvil cost.
  If the data field is empty, only the plain item matches.
- **Enchanted**, **Damaged** and **Renamed**: click to switch between *or not*, *only* and *not*.
- **Keep**: how many always stay in the network. If the rule matches several items, they count together. If several
  rules keep the same item, the first one counts. **Always craft** doesn't take from storage, so it ignores this.
- **Amount**: how many to stock in the block, or to craft at a time.

If you remove a mod, a rule for one of its items stays on the list with `[?]` after it and matches nothing. Delete it, or
add the item again when the mod is back.

If you add a filled bucket, the rule is for the bucket. Press the button beside it to switch to the
fluid inside.

In **Stock** mode, each rule has its own amount. A rule that matches several items counts them
together, so 64 of `#minecraft:logs` can be any mix of logs. For fluids the amount is in mB, and
one bucket is 1000 mB.

## Crafting

In **Insert** and **Stock** mode, the card can order crafts from your
[Crafting CPUs](../items-blocks/crafting_cpu.md). The button to the right of the modes has three
options:

- **Don't craft**: only use what's in storage.
- **Craft missing**: use what's in storage first and craft the rest. Only what's above **Keep** counts as available, even when another rule sets **Keep** for a whole tag.
- **Always craft**: craft everything and leave what's in storage alone.

The card only starts a craft when the block has room for the whole result. Finished items go to
your network's storage first, and the card picks them up from there.

If you cancel an **Always craft** order, the card won't take items from storage to replace it.

Only rules for a single item or fluid can be crafted. Tags and patterns always use what's in
storage.

> **Craft not starting?** Open the card's settings in the Advanced Node. They show what's wrong.

## Other settings

Above the list, from left to right:

- **Channel**: only use Storage Cards on this channel. If none is set, the card uses all of them.
- **Side**: which side of the block to use, for example the bottom of a furnace.
- **Redstone**: always run, or only run with or without a redstone signal at the node.
- **Ticks** sets how often the card runs. It slows down when there's little to move.

A run moves up to 8,192 items (128 stacks) and 8,192 buckets of fluid.

## Why isn't something moving?

- **Nothing moves.** Check the side and channel. The card ignores Storage Cards on the block it faces.
- **Only one item moves.** A steady supply of coal can keep the card busy every run. Give other
  items their own card with a rule for just those items.
- **A new drawer stays empty.** Give the card time to try again, especially on a large network.

## Recipe

<Recipe id="advanced_nodes:advanced_transfer_card" />
