# What Advanced Nodes changes in Nodeworks

Besides its own blocks and items, Advanced Nodes fixes and improves Nodeworks itself. These changes work
with the normal Nodeworks blocks too, and you don't have to turn anything on. Your Nodeworks file isn't
modified: the changes are applied each time the game starts.

- [New things you can do](#new-things-you-can-do)
- [Items that were lost or doubled](#items-that-were-lost-or-doubled)
- [Autocrafting](#autocrafting)
- [Machines and handlers](#machines-and-handlers)
- [Storage and filters](#storage-and-filters)
- [Networks and chunk loading](#networks-and-chunk-loading)
- [Devices](#devices)
- [Screens and settings](#screens-and-settings)
- [Scripts](#scripts)
- [Less lag](#less-lag)
- [Servers](#servers)

## New things you can do

- **Craft with fluids.** Processing Sets can use and make fluids. The Crafting CPU takes them from your
  network's tanks and puts the results back.
- **Use big amounts of fluid.** One slot of a Processing Set holds up to a million buckets. Before, the
  limit was 32,767 mB, about 32 buckets.
- **Let a recipe take different fluids.** With Substitutions, an input takes any of the fluids JEI lists
  for it. With Metadata: Any, it takes every variant of a fluid, such as any potion.
- **Order missing ingredients from JEI.** Ingredients your network can craft are marked in blue.
  Ctrl+click **+** to fill the grid and order them. For machine recipes, **+** orders the result.
- **Choose how exact ingredients have to be.** Recipe sets have a new Metadata setting. **Exact**, the
  default, never uses up your enchanted or renamed items unless the recipe asks for them. **Any** accepts
  them.
- **Empty a bucket into your network.** Right-click the items in a terminal with a filled bucket.
  Left-click still stores the bucket itself.

## Items that were lost or doubled

- Moving items out of the crafting grid, or filling it from a recipe, could double part of a stack when
  your inventory was nearly full. Items that fit nowhere could be lost.
- A Placer placed filled shulker boxes empty.
- An item that a Placer or User couldn't use could be lost. It now goes back where it came from.
- Two Users of the same owner could lose or double the items they held.
- With a Card Programmer or Portable Inventory Terminal open, a hotbar key could double or lose the card
  or Link Crystal inside.
- Taking a finished craft from the terminal could give you a renamed or enchanted copy from storage
  instead of the item that was crafted.
- When a protection mod stopped you from replacing a Pipe with a Node, you kept an extra Pipe.
- A block that was blown up or removed by another mod wasn't cleaned up. A Scripting Terminal lost its
  scripts, a User lost its item, and a Controller could keep its chunks loaded.
- When a script handled what a Breaker broke, the drops were always lost. What the script doesn't take now
  goes into your network.
- `network:shapeless` could lose the ingredients when storage was full, never gave back empty bottles and
  buckets, and emptied shulker boxes when it dyed them.
- When `network:insert` ran out of room, undoing it could take items out of storage that were there
  before.

## Autocrafting

- A craft goes to the smallest free CPU it fits in, so your big CPUs stay free for big crafts. To go back to
  the largest first, set `smallestCpuFirst` to `false` in `advanced_nodes-server.toml`.
- A craft that doesn't fit in the CPU is refused right away instead of failing halfway.
- Crafts only go to a CPU that is really free, loaded and big enough, counting byproducts and leftovers
  too.
- A craft takes its ingredients from storage as soon as it starts, so two crafts can't count on the same
  items.
- Recipes that go in a circle, such as ingots from nuggets and nuggets from ingots, no longer start a
  craft that can't work. You are told what is missing instead.
- A craft that would take far too many steps is refused. Before, it could freeze the server.
- Potions and other items that only differ in their data are no longer mixed up.
- Ordering a plain item could pick a recipe for a renamed or enchanted copy, and then order it again and
  again.
- Results are put behind any Storage Card that takes them. Before, they could stay stuck in the machine
  when the first card on a block kept them out.
- Finished parts of a big fluid order are handed over while the rest is still being made, as with
  items.
- Craft Requesters and stockers no longer wait forever for a craft whose CPU was unloaded in the
  meantime.
- A Craft Requester remembers its craft after a reload, so it doesn't order it twice or show it as
  running for good.
- Storage Meters and Craft Requesters show why their own craft failed. Before, it could be the reason of
  another block's craft.

## Machines and handlers

- A recipe's ingredients only go into a machine when all of them fit, so nothing gets stranded in it
  halfway.
- A craft waits for a busy machine instead of being cancelled.
- Crafts that share a machine no longer take each other's results.
- Batches are spread evenly over a handler's machines instead of filling the first one.
- After a reload, a craft goes on with the same machines it was using.
- After a reload, a set that runs one batch at a time only makes what is left.
- Loading or breaking a handler no longer switches off another one at the same coordinates in a different
  dimension.
- The Multi-Processing Handler's list always shows the recipes you picked, also on networks with more
  than 256 Processing Sets.
- A Processing Handler remembers the channel you picked for potions and other items with data.
- Saving a Processing Set keeps the data other mods or datapacks stored on it.

## Storage and filters

- A Storage Card's filter also applies to fluids.
- A Storage Card's filter also applies when a script puts a craft's items into it.
- Fluids with different data, such as two potions, are told apart. Before, they counted as the same
  fluid.
- Transfer Cards can use the white channel. Before, picking it did nothing and the card used every
  channel.
- Stockers and importers no longer count items that are moved into the storage they are already in, which
  made them stop too early.

## Networks and chunk loading

- When unloaded chunks cut off part of a network from its Controller, automation and crafting there pause
  until it is back. You can still use terminals to store and take out items.
- When an explosion takes out several blocks at once, everything behind them is properly
  disconnected.
- Linked Focus Nodes keep their link when one of them is unloaded.
- Two laser links side by side no longer count as blocked when only one of them is.
- Nodes no longer load the chunk next to them just to look at it.

## Devices

- A Storage Meter that can't reach a Controller switches off. Before, it could keep showing an old count
  and giving a signal.
- Monitors no longer stop updating when a chunk at the same coordinates loads in another dimension.
- The Grapple Beam's hook disappears when its player logs out or changes dimension.

## Screens and settings

- Text you typed in a Scripting Terminal is saved when you die or get pushed away from it.
- With an Instruction Set or Processing Set open, a hotbar key could make you overwrite the recipe of
  another set.
- A filter you typed in a Breaker, Placer or User is kept when you click another button right after.
- Scrolling an amount up from 1 with Shift or Ctrl now goes to 10 or 64, not 11 or 65.

## Scripts

- Every function in a script now has a time limit. Before, an endless loop in some of them could freeze
  the server.
- A Scripting Terminal can still be opened after a handler with many items took too long.
- Scripts that look for one variant of an item, such as one potion, only move that variant.
- `network:insert` checks for the exact item and follows Storage Card filters when it looks for
  room.
- `network:insert` no longer counts a tank twice when it has two Storage Cards.
- `card:insert` looks for room for the crafted item with its data, not for the plain item.
- Presets take turns instead of all running at once, and a slow one can't hold up the others.
- A stocker that has waited a minute for a free CPU tells you so, once.

## Less lag

- Each network keeps a shared count of its storage and refreshes it every second, or faster while someone
  has a terminal open. Before, many blocks counted everything for themselves.
- Storage Meters and stockers use that shared count.
- Crafts with missing ingredients are checked against that count first, so trying again costs little.
- Stockers wait before they try a failed craft again, and don't plan anything while every CPU is
  busy.
- Stockers only count the items they are looking for.
- A change to one network no longer makes all the others look for their blocks again.
- Looking for a network's blocks goes through each group of storage blocks only once.
- Processing Sets are read once instead of every time the network is checked.
- Export Chests with nothing to do cost almost nothing.
- Planning a craft remembers the crafting recipes it already looked up.
- Planning a craft reads your storage once instead of once per ingredient.
- Moving or crafting an item goes straight to that item instead of checking everything in storage.
- Counting an item in a chest no longer copies every stack in it.
- Counting items in an AE2 network is faster.
- Reading a Sophisticated Storage controller is faster.
- Opening a Processing Handler with many recipes is faster.

## Servers

- A card name that ends in a very long number no longer crashes the server.
- A filter with thousands of nested `$item:` prefixes no longer crashes the server.
- Players can only change a handler's settings while they have its screen open. Before, anyone nearby could
  with a modified client, even in spectator mode.
- Fixes an error on dedicated servers that could happen while Processing Sets were loading.

---

The changes to the code are in [nodeworks-patches/patches](../nodeworks-patches/patches), one file per
change. How they work is explained in [DEVELOPMENT.md](DEVELOPMENT.md).
