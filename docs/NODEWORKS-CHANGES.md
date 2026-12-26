# What Advanced Nodes changes in Nodeworks

Besides its own blocks and items, Advanced Nodes changes some things in Nodeworks itself. The changes work
with the normal Nodeworks blocks too, and you don't have to turn anything on. Your Nodeworks file stays as
it is: the changes are applied each time the game starts.

The number after each line is the patch that makes the change.

- [Fluid crafting](#fluid-crafting)
- [Recipes and terminals](#recipes-and-terminals)
- [Autocrafting](#autocrafting)
- [Machines and handlers](#machines-and-handlers)
- [Items and storage](#items-and-storage)
- [Networks and chunk loading](#networks-and-chunk-loading)
- [Devices](#devices)
- [Screens and settings](#screens-and-settings)
- [Scripts](#scripts)
- [Performance](#performance)
- [Servers](#servers)

## Fluid crafting

- Processing Sets can use and make fluids. The Crafting CPU takes them from your network's tanks and puts
  the results back. ([0047](../nodeworks-patches/patches/0047-Craft-with-fluids.patch))
- One slot of a Processing Set holds up to a million buckets. ([0050](../nodeworks-patches/patches/0050-Let-a-slot-of-a-Processing-Set-hold-up-to-a-million-buckets.patch))
- With Substitutions, an input takes any of the fluids JEI lists for it. With Metadata: Any, it takes every
  variant of a fluid, such as any potion. ([0051](../nodeworks-patches/patches/0051-Let-a-recipe-take-any-fluid-of-a-tag-or-a-fluid-with-any-data.patch))
- When you break a Crafting CPU, the fluid in it goes back into your network's tanks, also into one whose Storage Card
  has rules against it if nothing else has room. ([0100](../nodeworks-patches/patches/0100-Pour-a-broken-CPU-s-fluid-into-any-tank-with-room.patch))
- Finished parts of a big fluid order are handed over while the rest is still being made. ([0052](../nodeworks-patches/patches/0052-Hand-a-crafted-fluid-over-while-the-rest-is-made.patch))
- Fluids with different data, such as two potions, are told apart. ([0049](../nodeworks-patches/patches/0049-Tell-fluids-with-different-data-apart.patch))

## Recipes and terminals

- JEI marks ingredients your network can craft in blue. Ctrl+click **+** to fill the grid and order them. For
  machine recipes, **+** orders the result. ([0001](../nodeworks-patches/patches/0001-Craft-missing-recipe-inputs-from-JEI.patch))
- Recipe sets have a Metadata setting. **Exact**, the default, only uses enchanted or renamed items if the
  recipe asks for them. **Any** accepts them. ([0003](../nodeworks-patches/patches/0003-Add-Metadata-Exact-Any-to-recipe-sets.patch))
- Right-click the items in a terminal with a filled bucket to empty it into your network's tanks. ([0048](../nodeworks-patches/patches/0048-Empty-a-bucket-into-the-network-from-the-terminal.patch))
- Moving items out of the crafting grid, or filling it from a recipe, works with a nearly full inventory. ([0039](../nodeworks-patches/patches/0039-Never-duplicate-or-lose-items-in-an-Inventory-Terminal.patch))
- When you take a finished craft from the terminal, you get the plain item first, and a renamed or enchanted
  one only if there is no other. ([0073](../nodeworks-patches/patches/0073-Hand-out-the-item-that-was-crafted.patch))
- Terminals search and sort by item names in your own language. ([0085](../nodeworks-patches/patches/0085-Search-and-sort-a-terminal-by-the-names-the-player-sees.patch))
- You can order up to a million items at once from a terminal. ([0086](../nodeworks-patches/patches/0086-Order-up-to-a-million-at-once-from-a-terminal.patch))
- The window for ordering a craft has buttons that set the amount to 1, 16, 64 or 1000, or multiply it by 2, 5,
  10 or 100. ([0092](../nodeworks-patches/patches/0092-Set-or-multiply-the-count-of-an-order-with-a-button.patch))
- When a craft you ordered can't start, the window for ordering shows why under the item it was for, also when the
  next one from JEI is already open. ([0102](../nodeworks-patches/patches/0102-Show-why-a-craft-failed-under-the-item-it-was-for.patch))
- While you hold Shift, items in a terminal stay in their place. ([0088](../nodeworks-patches/patches/0088-Keep-items-in-their-place-in-a-terminal-while-Shift-is-held.patch))

## Autocrafting

- The Network Controller has a **CPU Order** setting: crafts go to the smallest Crafting CPU they
  fit in, or to the largest first. (part of the add-on, not a patch)
- A craft only starts if everything it has to hold at once fits in the CPU. ([0002](../nodeworks-patches/patches/0002-Reject-crafts-the-CPU-can-t-hold.patch))
- Choosing a CPU also counts byproducts and leftovers, and skips CPUs that are in use or not loaded. ([0020](../nodeworks-patches/patches/0020-Pick-a-CPU-that-is-really-free-and-has-room.patch))
- A craft takes its ingredients from storage as soon as it starts, so two crafts don't count on the same
  items. ([0041](../nodeworks-patches/patches/0041-Take-a-craft-s-stored-ingredients-when-it-starts.patch))
- A craft that would need its own result, such as ingots from nuggets that come from ingots, isn't started.
  You are told what is missing. ([0054](../nodeworks-patches/patches/0054-Refuse-a-craft-that-would-need-its-own-result.patch))
- A craft that takes too many steps to plan is refused. ([0042](../nodeworks-patches/patches/0042-Refuse-a-craft-that-takes-too-many-steps-to-plan.patch))
- Potions and other items that only differ in their data are kept apart while crafting. ([0011](../nodeworks-patches/patches/0011-Keep-recipe-variants-that-share-an-item-id-apart.patch))
- Ordering a plain item uses the recipe for the plain item, not one for a renamed or enchanted copy. ([0045](../nodeworks-patches/patches/0045-Make-a-plain-item-with-a-recipe-for-the-plain-item.patch))
- If an item has several recipes, one that has all its ingredients is used, also for the ingredients. ([0129](../nodeworks-patches/patches/0129-Use-another-recipe-when-the-first-one-can-t-be-made.patch))
- Results are put behind any Storage Card that takes them, also when several cards are on one block. ([0065](../nodeworks-patches/patches/0065-Look-for-room-behind-every-Storage-Card-that-takes-a-craft-s-item.patch))
- After a craft that storage had no room for, Storage Meters and Craft Requesters wait until there is room. They don't
  craft what no Storage Card takes. ([0101](../nodeworks-patches/patches/0101-Don-t-craft-for-a-block-again-what-storage-has-no-room-for.patch))
- Craft Requesters and stockers carry on when the CPU that ran their craft was unloaded in the meantime. ([0040](../nodeworks-patches/patches/0040-Don-t-wait-forever-for-a-craft-whose-CPU-loaded-anew.patch))
- A craft in a world from an old Nodeworks version keeps the data of its items when it ends, and drops at the CPU
  what storage has no room for. ([0124](../nodeworks-patches/patches/0124-Keep-every-item-when-a-CPU-ends-a-craft-from-an-old-save.patch))
- CPUs remember the outcome of their last 128 orders. Stockers count batches still being crafted when a script restarts. ([0135](../nodeworks-patches/patches/0135-Track-craft-orders-by-id-and-keep-their-results-across-reloads.patch))
- A Craft Requester remembers its craft after a reload. ([0060](../nodeworks-patches/patches/0060-Let-a-Craft-Requester-find-its-craft-again-after-a-reload.patch))
- A tank made of several blocks counts once in terminals and Storage Meters, however many of its blocks have a
  Storage Card. ([0099](../nodeworks-patches/patches/0099-Count-a-tank-of-several-blocks-once-in-the-network-s-totals.patch))
- Storage Meters and Craft Requesters show why their own craft failed. ([0064](../nodeworks-patches/patches/0064-Show-a-Storage-Meter-and-Craft-Requester-why-their-own-craft-failed.patch))

## Machines and handlers

- Ingredients only go into a machine when there is room for all of them. ([0004](../nodeworks-patches/patches/0004-Send-processing-inputs-in-whole-batches.patch))
- A craft waits for a busy machine. ([0007](../nodeworks-patches/patches/0007-Wait-for-a-busy-machine-instead-of-cancelling-the-craft.patch))
- The list of recipes a script's handler takes is always up to date, and Handler blocks come first on the network it is on now. ([0097](../nodeworks-patches/patches/0097-Ask-the-network-as-it-is-now-which-recipes-a-script-takes.patch))
- Handlers in a script wait for a busy machine too. ([0089](../nodeworks-patches/patches/0089-Let-a-script-s-handler-wait-for-a-busy-machine-too.patch))
- Crafts that share a machine each get their own results. ([0008](../nodeworks-patches/patches/0008-Share-one-output-collector-per-machine-between-crafts.patch))
- The Processing Handler and the Multi-Processing Handler have a **Work in Batches** setting that keeps
  the ingredients of a batch together in one machine. It is off for Handlers placed before the setting existed. (part
  of the add-on, not a patch)
- If a machine has Storage Cards for all of a recipe's ingredients, each batch goes whole into one such machine
  and is never split, unless **Work in Batches** is off. Only the Advanced Multi-Processing Handler can spread batches evenly over them. ([0012](../nodeworks-patches/patches/0012-Spread-a-handler-s-batches-across-its-machines.patch))
- After a reload, a craft goes on with the same machines. ([0006](../nodeworks-patches/patches/0006-Resume-a-craft-on-the-machines-it-was-using.patch))
- After a reload, a set that runs one batch at a time makes what is left. ([0005](../nodeworks-patches/patches/0005-Keep-a-serial-set-s-remaining-batches-across-a-reload.patch))
- A set that runs one batch at a time only waits for crafts of its own network. ([0130](../nodeworks-patches/patches/0130-Let-a-serial-recipe-wait-only-for-its-own-network.patch))
- Handlers at the same coordinates in different dimensions are told apart. ([0025](../nodeworks-patches/patches/0025-Tell-handlers-in-different-dimensions-apart.patch))
- A recipe that comes in over an antenna uses the Handler on the network of its Processing Storage, whatever else
  the Broadcast Antenna touches. One antenna can send the recipes of several networks. ([0131](../nodeworks-patches/patches/0131-Find-a-broadcast-recipe-s-handler-on-the-Processing-Storage-s-network.patch))
- When several networks offer the same recipe over antennas, a craft uses the Handler of the network it was planned
  with. ([0133](../nodeworks-patches/patches/0133-Run-a-recipe-on-the-network-it-was-planned-for.patch))
- The Multi-Processing Handler's list always shows the recipes you picked, also with more than 256 Processing
  Sets. ([0023](../nodeworks-patches/patches/0023-Never-cut-a-handler-s-own-recipes-off-its-list.patch))
- A Processing Handler remembers the channel you picked for potions and other items with data. ([0075](../nodeworks-patches/patches/0075-Remember-a-Processing-Handler-s-channel-for-an-item-with-data.patch))
- Saving a Processing Set keeps the data other mods or datapacks stored on it. ([0022](../nodeworks-patches/patches/0022-Keep-other-data-on-a-Processing-Set-when-it-is-saved-again.patch))

## Items and storage

- A Storage Card's filter also applies to fluids. ([0053](../nodeworks-patches/patches/0053-Let-a-fluid-into-storage-only-where-its-card-s-rules-allow-it.patch))
- A Storage Card's filter also applies when a script puts a craft's items into it. ([0057](../nodeworks-patches/patches/0057-Check-a-Storage-Card-s-rules-for-a-craft-s-items-too.patch))
- Placers keep an item's data, such as the contents of a shulker box. ([0068](../nodeworks-patches/patches/0068-Place-a-block-with-the-data-of-its-item.patch))
- An item that a Placer or User can't use goes back where it came from. ([0074](../nodeworks-patches/patches/0074-Put-an-item-a-Placer-or-User-can-t-use-back-where-it-was.patch))
- Users of the same owner each keep their own item. ([0069](../nodeworks-patches/patches/0069-Give-every-User-back-its-own-item.patch))
- Blocks removed by an explosion or another mod are cleaned up as if a player broke them: a Scripting Terminal
  drops with its scripts, a User gives back its item, and a Controller lets go of its chunks. ([0078](../nodeworks-patches/patches/0078-Clean-up-after-a-block-that-no-player-broke.patch))
- Replacing a Pipe with a Node asks protection mods first. ([0043](../nodeworks-patches/patches/0043-Ask-protection-mods-before-a-Node-replaces-a-Pipe.patch))
- Transfer Cards can use the white channel. ([0076](../nodeworks-patches/patches/0076-Let-a-Transfer-Card-use-the-white-channel.patch))
- Transfer Cards move up to 8,192 items and 8,192 buckets of fluid per run. Round-robin splits fluids evenly. ([0090](../nodeworks-patches/patches/0090-Let-a-Transfer-Card-move-as-much-per-run-as-a-script.patch))
- Stockers and importers don't count moves into the storage an item is already in. ([0067](../nodeworks-patches/patches/0067-Don-t-count-moving-items-into-the-storage-they-are-in.patch))
- An Export Chest only takes items out of storage that it has room for. ([0114](../nodeworks-patches/patches/0114-Only-take-what-an-Export-Chest-has-room-for.patch))
- Importers and Transfer Cards put exactly as many items into their targets as they take out of an ME
  network. ([0115](../nodeworks-patches/patches/0115-Import-from-an-ME-network-only-what-it-gives-out.patch))
- Moves into a full ME network leave the items where they are. Items that fit nowhere drop at the Scripting Terminal
  or Node that moved them. ([0116](../nodeworks-patches/patches/0116-Ask-an-ME-network-for-room-before-taking-items-for-it.patch))
- A Transfer Card on an ME network doesn't move items into another ME Interface of the same
  network. ([0117](../nodeworks-patches/patches/0117-Don-t-let-a-Transfer-Card-move-an-ME-network-s-contents-into-itself.patch))
- With Storage Cards on several sides of a block, the network uses and counts the items of every side, also when
  each side shows other slots. What several sides show counts once. ([0128](../nodeworks-patches/patches/0128-Use-the-items-on-every-side-of-a-block-with-several-Storage-Cards.patch))
- A move only puts as many items into a block as the other one really gave out, also from a block that gives out whole
  stacks only. ([0126](../nodeworks-patches/patches/0126-Don-t-duplicate-what-a-storage-only-gives-out-whole.patch))
- When a network has more Transfer Cards and Export Chests than it has time for in a tick, they take turns. ([0127](../nodeworks-patches/patches/0127-Give-every-Transfer-Card-and-Export-Chest-of-a-network-its-turn.patch))

## Networks and chunk loading

- When unloaded chunks cut off part of a network from its Controller, automation and crafting there pause
  until it is back. You can still use terminals to store and take out items. ([0036](../nodeworks-patches/patches/0036-Pause-what-is-cut-off-from-its-controller-by-unloaded-chunks.patch))
- When several blocks disappear at once, such as in an explosion, everything behind them is
  disconnected. ([0081](../nodeworks-patches/patches/0081-Cut-a-network-off-when-several-of-its-blocks-go-in-one-tick.patch))
- Linked Focus Nodes keep their link when one of them is unloaded. ([0084](../nodeworks-patches/patches/0084-Keep-a-Focus-Node-s-links-when-a-chunk-unloads.patch))
- Laser links side by side are blocked separately. ([0046](../nodeworks-patches/patches/0046-Tell-laser-links-with-the-same-shape-apart.patch))
- Nodes don't load the chunk next to them to look at it. ([0038](../nodeworks-patches/patches/0038-Don-t-load-a-chunk-to-look-at-what-is-next-to-a-Node.patch))

## Devices

- A Storage Meter switches off while it can't reach a Controller. ([0061](../nodeworks-patches/patches/0061-Switch-a-Storage-Meter-off-while-it-reaches-no-controller.patch))
- A Storage Meter set to 0 shows that it is idle, even while its last craft is still running. ([0132](../nodeworks-patches/patches/0132-Show-a-switched-off-Storage-Meter-as-idle.patch))
- Monitors at the same coordinates in different dimensions are told apart. ([0059](../nodeworks-patches/patches/0059-Keep-a-Monitor-going-while-another-dimension-is-loaded.patch))
- A User fills buckets and bottles from a liquid in front of it, and gets back an empty bucket when it pours
  one out. ([0107](../nodeworks-patches/patches/0107-Let-a-User-fill-and-empty-buckets-and-bottles.patch))
- A Placer places doors, beds and tall plants whole, and keeps what can't stand in front of it, such as a
  flower without soil. With redstone, blocks face the way they do from a script. An emptied powder snow
  bucket comes back as a bucket. ([0108](../nodeworks-patches/patches/0108-Place-both-halves-of-a-door-with-a-Placer-and-nothing-that-can-t-stand.patch))
- The Grapple Beam's hook disappears when its player logs out or changes dimension. ([0080](../nodeworks-patches/patches/0080-Remove-a-Grapple-Beam-hook-whose-player-is-gone.patch))

## Screens and settings

- Text you typed in a Scripting Terminal is saved when you die or get pushed away from it. ([0082](../nodeworks-patches/patches/0082-Save-a-script-when-the-server-closes-the-Terminal.patch))
- A recipe is always saved into the set you opened, also if you swap the item in your hand with a hotbar
  key. ([0083](../nodeworks-patches/patches/0083-Save-a-recipe-into-the-set-it-was-opened-from.patch))
- The same goes for the card in a Card Programmer and the Link Crystal in a Portable Inventory Terminal. ([0077](../nodeworks-patches/patches/0077-Don-t-copy-a-card-or-crystal-into-another-programmer-or-terminal.patch))
- A filter you typed in a Breaker, Placer or User is kept when you click another button right after. ([0079](../nodeworks-patches/patches/0079-Keep-every-setting-a-click-in-a-device-s-screen-sends.patch))
- Scrolling an amount up from 1 with Shift or Ctrl goes to 10 or 64. ([0044](../nodeworks-patches/patches/0044-Scroll-a-count-from-1-to-a-round-number.patch))
- Shift + scroll changes an amount in both directions on a Mac too. ([0103](../nodeworks-patches/patches/0103-Scroll-a-count-up-with-Shift-held-on-a-Mac.patch))
- Fields for a whole number take calculations such as `13*7`, and `k`, `m`, `b` and `t` for thousand, million,
  billion and trillion. The result shows while you type. ([0091](../nodeworks-patches/patches/0091-Work-out-calculations-typed-into-a-number-field.patch))
- Enter on the numpad works wherever Enter does. ([0087](../nodeworks-patches/patches/0087-Let-the-numpad-s-Enter-confirm-wherever-Enter-does.patch))
- Craft trees and the Diagnostic Tool can show long network, handler and item names. ([0134](../nodeworks-patches/patches/0134-Send-long-names-to-the-client-without-a-disconnect.patch))

## Scripts

- Text in a script stays as you wrote it, such as `"minecraft:string"` or `"Status: OK"`. ([0104](../nodeworks-patches/patches/0104-Leave-strings-alone-when-taking-type-annotations-out-of-a-script.patch))
- Loops can go over Lua's own iterators, such as `for word in text:gmatch("%a+") do`. ([0105](../nodeworks-patches/patches/0105-Let-scripts-loop-over-Lua-s-own-iterators.patch))
- `network:find` finds one variant of an item, such as one potion, also behind other variants. ([0106](../nodeworks-patches/patches/0106-Find-the-variant-a-script-asks-for-behind-others-of-the-same-item.patch))
- The time limit applies to every function in a script. ([0071](../nodeworks-patches/patches/0071-Stop-every-script-function-that-takes-too-long.patch))
- Messages about functions that took too long are shortened. ([0058](../nodeworks-patches/patches/0058-Keep-a-terminal-usable-after-a-long-handler-timed-out.patch))
- What a script doesn't take of a Breaker's drops goes into your network. ([0070](../nodeworks-patches/patches/0070-Keep-a-Breaker-s-drops-when-a-script-handles-them.patch))
- `network:shapeless` checks for room first, keeps the data of its ingredients and gives back empty bottles
  and buckets. ([0072](../nodeworks-patches/patches/0072-Don-t-lose-items-in-network-shapeless.patch))
- `network:insert` checks for the exact item and follows Storage Card filters when it looks for room. ([0062](../nodeworks-patches/patches/0062-Check-the-room-for-a-network-insert-by-card-rules-and-item-data.patch))
- `network:insert` counts a tank with two Storage Cards once. ([0063](../nodeworks-patches/patches/0063-Count-a-tank-behind-two-Storage-Cards-once-in-network-insert.patch))
- When `network:insert` has to undo a move, it takes back exactly what it put in. ([0055](../nodeworks-patches/patches/0055-Undo-a-refused-insert-without-taking-other-items-along.patch))
- `card:insert` looks for room for the crafted item with its data. ([0066](../nodeworks-patches/patches/0066-Check-the-room-for-a-crafted-item-with-its-data-in-card-insert.patch))
- `insert` into some slots of a block, such as `card:slots(1, 2):insert(items)`, checks for room before it takes
  anything out of storage. ([0118](../nodeworks-patches/patches/0118-Try-a-move-into-some-slots-of-a-block-before-making-it.patch))
- `insert` only counts items that a block gives out, so not the fuel at the bottom of a
  furnace. ([0119](../nodeworks-patches/patches/0119-Only-start-an-insert-of-all-or-nothing-with-what-the-source-gives-out.patch))
- `network:insert` only drains as much fluid as your tanks take, also with an ME network among
  them. ([0120](../nodeworks-patches/patches/0120-Drain-only-as-much-fluid-as-each-tank-of-a-network-takes.patch))
- `card:findEach` and `card:count` can look for one variant of an item, such as one
  potion. ([0121](../nodeworks-patches/patches/0121-List-and-count-only-the-variant-a-script-asks-a-card-for.patch))
- `card:find` with a filter for several fluids gives the first one with its own amount. ([0122](../nodeworks-patches/patches/0122-Count-one-fluid-when-a-script-finds-one-behind-a-card.patch))
- `network:count` counts the items on every side of a block with several Storage Cards. ([0123](../nodeworks-patches/patches/0123-Count-the-items-on-every-side-of-a-block-with-several-Storage-Cards.patch))
- Scripts that look for one variant of an item, such as one potion, only move that variant. ([0056](../nodeworks-patches/patches/0056-Move-only-the-variant-of-an-item-a-script-asked-for.patch))
- What a script finds in network storage is moved from every storage that has
  some. ([0094](../nodeworks-patches/patches/0094-Move-what-a-script-found-from-everywhere-it-is-stored.patch))
- An importer's round robin has two more modes. `:roundrobin(8, "lazy")` gives each target what fits and moves on,
  `:roundrobin(8, "forced")` waits until each target has its full share. Both share out evenly, also when items arrive
  a few at a time. ([0113](../nodeworks-patches/patches/0113-Add-a-lazy-and-a-forced-round-robin-to-the-importer.patch))
- Stockers can keep fluids in stock. ([0093](../nodeworks-patches/patches/0093-Keep-a-fluid-in-stock-with-a-stocker.patch))
- A stocker doesn't craft a fluid its target has no room for. ([0096](../nodeworks-patches/patches/0096-Don-t-craft-a-fluid-the-target-has-no-room-for.patch))
- A stocker first uses up the items it crafted that didn't fit into its target. After a craft
  that network storage had no room for, it waits until there is. ([0098](../nodeworks-patches/patches/0098-Don-t-craft-again-what-a-stocker-s-target-takes-no-more-of.patch))
- `network:shapeless` takes tags as ingredients. ([0095](../nodeworks-patches/patches/0095-Let-network-shapeless-take-any-item-of-a-tag.patch))
- Presets take turns instead of all running on the same tick. ([0014](../nodeworks-patches/patches/0014-Stagger-presets-and-keep-the-scheduler-fair.patch))
- A stocker that has waited a minute for a free CPU says so, once. ([0018](../nodeworks-patches/patches/0018-Say-once-when-a-stocker-has-waited-a-minute-for-a-CPU.patch))

## Performance

- Each network keeps a shared count of its storage. It is refreshed every second, or faster while someone has
  a terminal open. ([0032](../nodeworks-patches/patches/0032-Read-a-network-s-storage-every-second-and-keep-count-per-storage.patch))
- Storage Meters and stockers use that shared count. ([0033](../nodeworks-patches/patches/0033-Decide-from-the-network-s-counts-instead-of-reading-storage.patch))
- Crafts are checked against that count before storage is searched. ([0034](../nodeworks-patches/patches/0034-Check-what-the-network-last-saw-before-planning-a-craft-for-real.patch))
- Stockers wait before they try a failed craft again, and don't plan anything while every CPU is busy. ([0015](../nodeworks-patches/patches/0015-Stop-stockers-from-replanning-crafts-that-can-t-start.patch))
- Stockers only count the items they are looking for. ([0016](../nodeworks-patches/patches/0016-Count-a-stocker-s-stock-per-item.patch))
- A change to one network only makes that network look for its blocks again. ([0035](../nodeworks-patches/patches/0035-Keep-the-walked-network-until-something-in-it-changes.patch))
- Looking for a network's blocks goes through each group of storage blocks once. ([0019](../nodeworks-patches/patches/0019-Search-each-storage-cluster-once-per-network-walk.patch))
- Processing Sets are read once and remembered until they change. ([0009](../nodeworks-patches/patches/0009-Decode-each-Processing-Set-once.patch))
- Export Chests with nothing to do use the shared count. ([0010](../nodeworks-patches/patches/0010-Make-idle-Export-Chests-nearly-free.patch))
- Planning a craft remembers the crafting recipes it already looked up. ([0013](../nodeworks-patches/patches/0013-Cache-crafting-recipe-lookups-while-planning.patch))
- Planning a craft reads storage once. ([0029](../nodeworks-patches/patches/0029-Read-storage-once-while-planning-a-craft.patch))
- Moving or crafting an item goes straight to that item. ([0030](../nodeworks-patches/patches/0030-Go-straight-to-the-item-a-move-or-a-craft-asks-for.patch))
- Counting an item reads what is in a slot without copying the stack. ([0028](../nodeworks-patches/patches/0028-Read-what-is-in-a-slot-without-copying-the-stack.patch))
- Counting an item in an AE2 network looks it up directly. ([0027](../nodeworks-patches/patches/0027-Look-an-item-up-in-AE2-storage-without-hashing-its-components.patch))
- A Sophisticated Storage controller is read one storage at a time. ([0031](../nodeworks-patches/patches/0031-Read-a-storage-controller-one-storage-at-a-time.patch))
- Saving the world reuses the saved form of recipe sets and cards until they change. ([0109](../nodeworks-patches/patches/0109-Encode-a-card-s-data-for-saving-only-when-it-changed.patch))
- A new count on a Storage Meter or Monitor doesn't make the game save the chunk again. ([0110](../nodeworks-patches/patches/0110-Don-t-save-a-chunk-again-for-the-count-a-block-shows.patch))
- With a rule for many items, a Transfer Card that exports remembers what the block in front of it refuses and offers it less often, but at least every
  30 seconds. It searches for about a tenth of a millisecond per tick and then goes on in the next one. The server
  config sets both (`refusedItemRetryTicks`, `transferCardSearchMicrosPerTick`). ([0111](../nodeworks-patches/patches/0111-Offer-what-a-block-keeps-refusing-less-often.patch))
- A Transfer Card that imports has the same limits. A round-robin over many Storage Cards goes on where it stopped,
  too. ([0112](../nodeworks-patches/patches/0112-Limit-what-an-importing-Transfer-Card-does-per-tick.patch))
- A Processing Handler's recipe list looks up the network once. ([0024](../nodeworks-patches/patches/0024-Look-up-the-network-once-for-a-handler-s-recipe-list.patch))

## Servers

- Card names can end in a number of any length. ([0037](../nodeworks-patches/patches/0037-Allow-any-number-at-the-end-of-a-card-s-name.patch))
- Filters can have up to four `$item:` prefixes in a row. ([0017](../nodeworks-patches/patches/0017-Limit-how-deep-filter-prefixes-nest.patch))
- A regex rule that takes far too long to check matches nothing. ([0125](../nodeworks-patches/patches/0125-Stop-a-filter-pattern-that-would-never-finish.patch))
- A handler's settings can only be changed by a player who has its screen open. ([0026](../nodeworks-patches/patches/0026-Only-change-a-Handler-from-its-own-open-GUI.patch))
- Dedicated servers don't load client code for Processing Sets. ([0021](../nodeworks-patches/patches/0021-Keep-client-types-out-of-ProcessingSet.patch))

---

How the patches work is explained in [DEVELOPMENT.md](DEVELOPMENT.md).
