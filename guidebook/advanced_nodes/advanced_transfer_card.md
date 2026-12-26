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

Rules decide what the card moves. A card can have up to 32. To add one, do any of these:

- Click **+ Add rule** and type it. You get suggestions as you type.
- Click the list with an item in your hand.
- Shift-click an item in your inventory.
- Drag an item or a fluid in from JEI.

You can type the same rules as on an Import or Export Chest:

| Rule                   | What it matches                      |
| ---------------------- | ------------------------------------ |
| `minecraft:iron_ingot` | one item                             |
| `#minecraft:logs`      | all items with this tag              |
| `minecraft:*`          | everything from a mod                |
| `/^.*_ore$/`           | everything that matches a regex      |
| `$fluid:minecraft:lava` | one fluid                          |
| `$fluid:*`             | all fluids                           |

A rule for a plain item also matches damaged or enchanted ones.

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
- **Craft missing**: use what's in storage first and craft the rest.
- **Always craft**: craft everything and leave what's in storage alone.

The card only starts a craft when the block has room for the whole result. Finished items go to
your network's storage first, and the card picks them up from there.

Each card remembers its own orders across reloads. If you cancel an **Always craft** order,
the card won’t take items from storage to replace it.

Only rules for a single item or fluid can be crafted. Tags and patterns always use what's in
storage.

> **Craft not starting?** Open the card's settings in the Advanced Node. They show what's wrong.

## Other settings

Above the list, from left to right:

- **Channel**: only use Storage Cards on this channel. If none is set, the card uses all of them.
- **Side**: which side of the block to use, for example the bottom of a furnace.
- **Redstone**: always run, or only run with or without a redstone signal at the node.
- **Ticks**: how often the card runs. When there is nothing to do, or the block uses little and still
  has plenty, it runs less often, up to four times slower. It speeds up again when the block uses more.

When a card has a lot to offer that isn't taken, such as everything in your network for a wall of locked
drawers, it remembers what was refused and offers it less often. While searching, it retries refused items
at least every 30 seconds, or on each run if it runs less often than that.

Once a rule finds an item that moves, it tries that same item directly on each run. It only searches again
when the item runs out or the destination stops taking it. The card can use the rest of that run to move
another item. If coal uses the entire allowance every run, other items and later rules can keep waiting.

In **Insert** and **Stock**, each rule that matches many items remembers its own item. Rules for a single
item still run independently. **Extract** remembers one item across all its rules, even if the list is empty.
**Round-robin** still splits transfers among Storage Cards.

To keep the game smooth, such a card only searches for a short time each tick and goes on in the next one. With
thousands of items it can take a few seconds to get to all of them.

Server owners can change both in `config/advanced_nodes-server.toml`: `refusedItemRetryTicks` and
`transferCardSearchMicrosPerTick`.

When a network has more Transfer Cards and Export Chests than it has time for in a tick, they take turns.

A run moves up to 8,192 items (128 stacks) and 8,192 buckets of fluid.

The card ignores Storage Cards on the block it is connected to.

## Recipe

<Recipe id="advanced_nodes:advanced_transfer_card" />
