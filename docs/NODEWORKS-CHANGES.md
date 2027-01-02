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
  the results back. ([0040](../nodeworks-patches/patches/0040-Craft-with-fluids.patch))
- One slot of a Processing Set holds up to a million buckets. ([0040](../nodeworks-patches/patches/0040-Craft-with-fluids.patch))
- With Substitutions, an input takes any of the fluids JEI lists for it. With Metadata: Any, it takes every
  variant of a fluid, such as any potion. ([0040](../nodeworks-patches/patches/0040-Craft-with-fluids.patch))
- When you break a Crafting CPU, the fluid in it goes back into your network's tanks, also into one whose Storage Card
  has rules against it if nothing else has room. ([0040](../nodeworks-patches/patches/0040-Craft-with-fluids.patch))
- Finished parts of a big fluid order are handed over while the rest is still being made. ([0040](../nodeworks-patches/patches/0040-Craft-with-fluids.patch))
- Fluids with different data, such as two potions, are told apart. ([0040](../nodeworks-patches/patches/0040-Craft-with-fluids.patch))

## Recipes and terminals

- JEI marks ingredients your network can craft in blue. Ctrl+click **+** to fill the grid and order them. For
  machine recipes, **+** orders the result. ([0001](../nodeworks-patches/patches/0001-Craft-missing-recipe-inputs-from-JEI.patch))
- Recipe sets have a Metadata setting. **Exact**, the default, only uses enchanted or renamed items if the
  recipe asks for them. **Any** accepts them. ([0003](../nodeworks-patches/patches/0003-Add-Metadata-Exact-Any-to-recipe-sets.patch))
- Right-click the items in a terminal with a filled bucket to empty it into your network's tanks. ([0041](../nodeworks-patches/patches/0041-Empty-a-bucket-into-the-network-from-the-terminal.patch))
- Moving items out of the crafting grid, or filling it from a recipe, works with a nearly full inventory. ([0034](../nodeworks-patches/patches/0034-Never-duplicate-or-lose-items-in-an-Inventory-Terminal.patch))
- When you take a finished craft from the terminal, you get the plain item first, and a renamed or enchanted
  one only if there is no other. ([0054](../nodeworks-patches/patches/0054-Hand-out-the-item-that-was-crafted.patch))
- When you can't hold all of a finished craft, the rest stays in the terminal's top row for you. ([0118](../nodeworks-patches/patches/0118-Keep-what-a-player-couldn-t-take-of-a-finished-craft-in-their-name.patch))
- Items with a stack size of their own are taken, dropped and gathered with a double-click by that size. ([0117](../nodeworks-patches/patches/0117-Go-by-a-stack-s-own-size-in-the-terminal.patch))
- Typing in terminal search leaves JEI bookmarks alone, even when the pointer is over an item. ([0107](../nodeworks-patches/patches/0107-Keep-typing-in-terminal-search-out-of-JEI-shortcuts.patch))
- Terminals search and sort by item names in your own language. ([0066](../nodeworks-patches/patches/0066-Search-and-sort-a-terminal-by-the-names-the-player-sees.patch))
- The search text stays in the Inventory Terminal when you change its layout, sorting or filter, resize the window or
  look into JEI. ([0120](../nodeworks-patches/patches/0120-Keep-the-search-text-of-the-Inventory-Terminal.patch))
- You can order as many items at once from a terminal as you like, up to 2,147,483,647. ([0071](../nodeworks-patches/patches/0071-Work-out-calculations-typed-into-a-number-field.patch))
- The window for ordering a craft has buttons that set the amount to 1, 16, 64 or 1000, or multiply it by 2, 5,
  10 or 100. ([0072](../nodeworks-patches/patches/0072-Set-or-multiply-the-count-of-an-order-with-a-button.patch))
- When a craft you ordered can't start, the window for ordering shows why under the item it was for, also when the
  next one from JEI is already open. ([0078](../nodeworks-patches/patches/0078-Show-why-a-craft-failed-under-the-item-it-was-for.patch))
- While you hold Shift, items in a terminal stay in their place. ([0068](../nodeworks-patches/patches/0068-Keep-items-in-their-place-in-a-terminal-while-Shift-is-held.patch))

## Autocrafting

- The Network Controller has a **CPU Order** setting: crafts go to the smallest Crafting CPU they
  fit in, or to the largest first. (part of the add-on, not a patch)
- A craft only starts if everything it has to hold at once fits in the CPU. If it doesn't, you see how much room the
  whole craft needs. ([0002](../nodeworks-patches/patches/0002-Reject-crafts-the-CPU-can-t-hold.patch))
- Choosing a CPU also counts byproducts and leftovers, and skips CPUs that are in use or not loaded. ([0020](../nodeworks-patches/patches/0020-Pick-a-CPU-that-is-really-free-and-has-room.patch))
- A craft takes its ingredients from storage as soon as it starts, so two crafts don't count on the same
  items. ([0035](../nodeworks-patches/patches/0035-Take-a-craft-s-stored-ingredients-when-it-starts.patch))
- A craft that would need its own result, such as ingots from nuggets that come from ingots, isn't started.
  You are told what is missing. ([0042](../nodeworks-patches/patches/0042-Refuse-a-craft-that-would-need-its-own-result.patch))
- A craft that takes too many steps to plan is refused. ([0036](../nodeworks-patches/patches/0036-Refuse-a-craft-that-takes-too-many-steps-to-plan.patch))
- Potions and other items that only differ in their data are kept apart while crafting. ([0011](../nodeworks-patches/patches/0011-Keep-recipe-variants-that-share-an-item-id-apart.patch))
- Ordering a plain item uses the recipe for the plain item, not one for a renamed or enchanted copy. ([0038](../nodeworks-patches/patches/0038-Make-a-plain-item-with-a-recipe-for-the-plain-item.patch))
- If an item has several recipes, one that has all its ingredients is used, also for the ingredients. ([0100](../nodeworks-patches/patches/0100-Use-another-recipe-when-the-first-one-can-t-be-made.patch))
- Results are put behind any Storage Card that takes them, also when several cards are on one block. ([0049](../nodeworks-patches/patches/0049-Look-for-room-behind-every-Storage-Card-that-takes-a-craft-s-item.patch))
- After a craft that storage had no room for, Storage Meters and Craft Requesters wait until there is room. They don't
  craft what no Storage Card takes. ([0077](../nodeworks-patches/patches/0077-Don-t-craft-again-what-there-is-no-room-for.patch))
- Craft Requesters and stockers carry on when the CPU that ran their craft was unloaded in the meantime. ([0048](../nodeworks-patches/patches/0048-Let-a-block-or-stocker-follow-its-own-craft-to-the-end.patch))
- A craft in a world from an old Nodeworks version keeps the data of its items when it ends, and drops at the CPU
  what storage has no room for. ([0095](../nodeworks-patches/patches/0095-Keep-every-item-when-a-CPU-ends-a-craft-from-an-old-save.patch))
- CPUs remember the outcome of their last 128 orders. Stockers count batches still being crafted when a script restarts. ([0104](../nodeworks-patches/patches/0104-Track-craft-orders-by-id-and-keep-their-results-across-reloads.patch))
- A Craft Requester remembers its craft after a reload. ([0048](../nodeworks-patches/patches/0048-Let-a-block-or-stocker-follow-its-own-craft-to-the-end.patch))
- A tank made of several blocks counts once in terminals and Storage Meters, however many of its blocks have a
  Storage Card. ([0099](../nodeworks-patches/patches/0099-Count-a-block-with-several-Storage-Cards-once-with-the-items-of-every-side.patch))
- Storage Meters and Craft Requesters show why their own craft failed. ([0048](../nodeworks-patches/patches/0048-Let-a-block-or-stocker-follow-its-own-craft-to-the-end.patch))

## Machines and handlers

- Ingredients only go into a machine when there is room for all of them. ([0004](../nodeworks-patches/patches/0004-Send-processing-inputs-in-whole-batches.patch))
- This also holds for recipes with several fluids: one fluid never takes the tank another one needs. ([0124](../nodeworks-patches/patches/0124-Check-the-room-for-all-fluids-of-a-recipe-together.patch))
- A craft waits for a busy machine. ([0007](../nodeworks-patches/patches/0007-Wait-for-a-busy-machine-instead-of-cancelling-the-craft.patch))
- When a machine step of a craft fails, the message says what it was making and where its handler or script is. ([0126](../nodeworks-patches/patches/0126-Say-which-step-of-a-craft-failed-and-where-its-handler-is.patch))
- The list of recipes a script's handler takes is always up to date, and Handler blocks come first on the network it is on now. ([0076](../nodeworks-patches/patches/0076-Ask-the-network-as-it-is-now-which-recipes-a-script-takes.patch))
- Handlers in a script wait for a busy machine too. ([0069](../nodeworks-patches/patches/0069-Let-a-script-s-handler-wait-for-a-busy-machine-too.patch))
- Crafts that share a machine each get their own results. ([0008](../nodeworks-patches/patches/0008-Share-one-output-collector-per-machine-between-crafts.patch))
- The Processing Handler and the Multi-Processing Handler have a **Work in Batches** setting that keeps
  the ingredients of a batch together in one machine. It is off for Handlers placed before the setting existed. (part
  of the add-on, not a patch)
- If a machine has Storage Cards for all of a recipe's ingredients, each batch goes whole into one such machine
  and is never split, unless **Work in Batches** is off. Only the Advanced Multi-Processing Handler can spread batches evenly over them. ([0012](../nodeworks-patches/patches/0012-Spread-a-handler-s-batches-across-its-machines.patch))
- After a reload, a craft goes on with the same machines. ([0006](../nodeworks-patches/patches/0006-Resume-a-craft-on-the-machines-it-was-using.patch))
- After a reload, a set that runs one batch at a time makes what is left. ([0005](../nodeworks-patches/patches/0005-Keep-a-serial-set-s-remaining-batches-across-a-reload.patch))
- A set that runs one batch at a time only waits for crafts of its own network. ([0102](../nodeworks-patches/patches/0102-Run-a-recipe-on-the-network-it-was-planned-for.patch))
- Handlers at the same coordinates in different dimensions are told apart. ([0025](../nodeworks-patches/patches/0025-Tell-handlers-in-different-dimensions-apart.patch))
- A recipe that comes in over an antenna uses the Handler on the network of its Processing Storage, whatever else
  the Broadcast Antenna touches. One antenna can send the recipes of several networks. ([0102](../nodeworks-patches/patches/0102-Run-a-recipe-on-the-network-it-was-planned-for.patch))
- When several networks offer the same recipe over antennas, a craft uses the Handler of the network it was planned
  with. ([0102](../nodeworks-patches/patches/0102-Run-a-recipe-on-the-network-it-was-planned-for.patch))
- The Multi-Processing Handler's list always shows the recipes you picked, also with more than 256 Processing
  Sets. ([0023](../nodeworks-patches/patches/0023-Never-cut-a-handler-s-own-recipes-off-its-list.patch))
- A Processing Handler remembers the channel you picked for potions and other items with data. ([0056](../nodeworks-patches/patches/0056-Remember-a-Processing-Handler-s-channel-for-an-item-with-data.patch))
- Saving a Processing Set keeps the data other mods or datapacks stored on it. ([0022](../nodeworks-patches/patches/0022-Keep-other-data-on-a-Processing-Set-when-it-is-saved-again.patch))

## Items and storage

- A Storage Card's filter also applies to fluids. ([0044](../nodeworks-patches/patches/0044-Check-a-Storage-Card-s-rules-for-fluids-and-a-craft-s-items-too.patch))
- A Storage Card's filter also applies when a script puts a craft's items into it. ([0044](../nodeworks-patches/patches/0044-Check-a-Storage-Card-s-rules-for-fluids-and-a-craft-s-items-too.patch))
- Placers keep an item's data, such as the contents of a shulker box. ([0083](../nodeworks-patches/patches/0083-Place-a-block-with-its-data-whole-and-only-where-it-can-stand.patch))
- An item that a Placer or User can't use goes back where it came from. ([0083](../nodeworks-patches/patches/0083-Place-a-block-with-its-data-whole-and-only-where-it-can-stand.patch), [0055](../nodeworks-patches/patches/0055-Give-every-User-back-its-own-item-also-one-it-can-t-use.patch))
- Users of the same owner each keep their own item. ([0055](../nodeworks-patches/patches/0055-Give-every-User-back-its-own-item-also-one-it-can-t-use.patch))
- Blocks removed by an explosion or another mod are cleaned up as if a player broke them: a Scripting Terminal
  drops with its scripts, a User gives back its item, and a Controller lets go of its chunks. ([0059](../nodeworks-patches/patches/0059-Clean-up-after-a-block-that-no-player-broke.patch))
- Replacing a Pipe with a Node asks protection mods first. ([0037](../nodeworks-patches/patches/0037-Ask-protection-mods-before-a-Node-replaces-a-Pipe.patch))
- With shaders, a Covered Vacuum Pipe looks like the block it is disguised as, also when that block glows. ([0123](../nodeworks-patches/patches/0123-Show-shaders-a-Covered-Pipe-as-the-block-it-is-disguised-as.patch))
- The marking on a Covered Vacuum Pipe stays steady on blocks with connected textures. ([0125](../nodeworks-patches/patches/0125-Keep-a-Covered-Pipe-s-marking-from-flickering-on-connected-textures.patch))
- Transfer Cards can use the white channel. ([0057](../nodeworks-patches/patches/0057-Let-a-Transfer-Card-use-the-white-channel.patch))
- Transfer Cards move up to 8,192 items and 2,147,483 buckets of fluid per run. Round-robin splits fluids evenly. ([0070](../nodeworks-patches/patches/0070-Let-a-Transfer-Card-move-as-much-per-run-as-a-script.patch))
- Stockers and importers don't count moves into the storage an item is already in. ([0050](../nodeworks-patches/patches/0050-Don-t-count-moving-items-into-the-storage-they-are-in.patch))
- An Export Chest only takes items out of storage that it has room for. ([0088](../nodeworks-patches/patches/0088-Only-take-what-an-Export-Chest-has-room-for.patch))
- Importers and Transfer Cards put exactly as many items into their targets as they take out of an ME
  network. ([0089](../nodeworks-patches/patches/0089-Import-from-an-ME-network-only-what-it-gives-out.patch))
- Moves into a full ME network leave the items where they are. Items that fit nowhere drop at the Scripting Terminal
  or Node that moved them. ([0090](../nodeworks-patches/patches/0090-Ask-an-ME-network-for-room-before-taking-items-for-it.patch))
- A Transfer Card on an ME network doesn't move items into another ME Interface of the same
  network. ([0091](../nodeworks-patches/patches/0091-Don-t-let-a-Transfer-Card-move-an-ME-network-s-contents-into-itself.patch))
- With Storage Cards on several sides of a block, the network uses and counts the items of every side, also when
  each side shows other slots. What several sides show counts once. ([0099](../nodeworks-patches/patches/0099-Count-a-block-with-several-Storage-Cards-once-with-the-items-of-every-side.patch))
- A move only puts as many items into a block as the other one really gave out, also from a block that gives out whole
  stacks only. ([0097](../nodeworks-patches/patches/0097-Don-t-duplicate-what-a-storage-only-gives-out-whole.patch))
- When a network has more Transfer Cards and Export Chests than it has time for in a tick, they take turns. ([0098](../nodeworks-patches/patches/0098-Give-every-Transfer-Card-and-Export-Chest-of-a-network-its-turn.patch))
- Rules of Storage Cards, Transfer Cards and Export Chests can leave items out, ask for enchanted, damaged or renamed
  items, and ignore parts of an item's data. ([0105](../nodeworks-patches/patches/0105-Leave-items-out-of-a-rule-list-and-match-by-wear-enchantments-or-name.patch))
- Transfer Cards and Export Chests can always keep an amount of an item or fluid in the network. ([0105](../nodeworks-patches/patches/0105-Leave-items-out-of-a-rule-list-and-match-by-wear-enchantments-or-name.patch))
- Storage that holds more than 2,147,483,647 of an item, or mB of a fluid, in one slot is counted in full. ([0108](../nodeworks-patches/patches/0108-Count-slots-and-tanks-that-hold-more-than-2-billion-in-full.patch))
- A network with more of an item or fluid than can be counted, such as with several endless tanks, shows the largest
  number, crafts from it, and counts right again once it holds less. ([0111](../nodeworks-patches/patches/0111-Count-a-network-right-that-holds-more-than-the-largest-number.patch))

## Networks and chunk loading

- When unloaded chunks cut off part of a network from its Controller, automation and crafting there pause
  until it is back. You can still use terminals to store and take out items. ([0031](../nodeworks-patches/patches/0031-Pause-what-is-cut-off-from-its-controller-by-unloaded-chunks.patch))
- When several blocks disappear at once, such as in an explosion, everything behind them is
  disconnected. ([0062](../nodeworks-patches/patches/0062-Cut-a-network-off-when-several-of-its-blocks-go-in-one-tick.patch))
- When a network is shut down by a second Controller or by a Handler's subnet connected to the main network, the
  Controller's screen says so and shows where. ([0110](../nodeworks-patches/patches/0110-Say-on-a-Controller-why-its-network-is-off.patch))
- Linked Focus Nodes keep their link when one of them is unloaded. ([0065](../nodeworks-patches/patches/0065-Keep-a-Focus-Node-s-links-when-a-chunk-unloads.patch))
- Laser links side by side are blocked separately. ([0039](../nodeworks-patches/patches/0039-Tell-laser-links-with-the-same-shape-apart.patch))
- A Focus Node can go into the middle of any link between two others, however many links they have. ([0116](../nodeworks-patches/patches/0116-Splice-a-Focus-Node-into-any-link-of-a-Focus-Node-with-several.patch))
- Nodes don't load the chunk next to them to look at it. ([0033](../nodeworks-patches/patches/0033-Don-t-load-a-chunk-to-look-at-what-is-next-to-a-Node.patch))

## Devices

- A Storage Meter switches off while it can't reach a Controller. ([0047](../nodeworks-patches/patches/0047-Switch-a-Storage-Meter-off-while-it-reaches-no-controller.patch))
- A Storage Meter set to 0 shows that it is idle, even while its last craft is still running. ([0101](../nodeworks-patches/patches/0101-Show-a-switched-off-Storage-Meter-as-idle.patch))
- Monitors at the same coordinates in different dimensions are told apart. ([0046](../nodeworks-patches/patches/0046-Keep-a-Monitor-going-while-another-dimension-is-loaded.patch))
- A User fills buckets and bottles from a liquid in front of it, and gets back an empty bucket when it pours
  one out. ([0082](../nodeworks-patches/patches/0082-Let-a-User-fill-and-empty-buckets-and-bottles.patch))
- A Placer places doors, beds and tall plants whole, and keeps what can't stand in front of it, such as a
  flower without soil. With redstone, blocks face the way they do from a script. An emptied powder snow
  bucket comes back as a bucket. ([0083](../nodeworks-patches/patches/0083-Place-a-block-with-its-data-whole-and-only-where-it-can-stand.patch))
- The Grapple Beam's hook disappears when its player logs out or changes dimension. ([0061](../nodeworks-patches/patches/0061-Remove-a-Grapple-Beam-hook-whose-player-is-gone.patch))

## Screens and settings

- Each filter rule of a Storage Card, Transfer Card or Export Chest opens in a menu of its own, where an item, one of its
  tags and all options can be chosen. The list shows items by name. ([0106](../nodeworks-patches/patches/0106-Edit-each-filter-rule-in-a-menu-of-its-own.patch))
- Text you typed in a Scripting Terminal is saved when you die or get pushed away from it. ([0063](../nodeworks-patches/patches/0063-Save-a-script-when-the-server-closes-the-Terminal.patch))
- A name, filter, amount or script you typed stays when you resize the window, look into JEI or pick a network's
  colour. ([0121](../nodeworks-patches/patches/0121-Keep-what-is-typed-on-a-screen-when-the-window-changes-size.patch))
- Undo in a Scripting Terminal never brings text of a closed tab into another script. ([0122](../nodeworks-patches/patches/0122-Forget-the-undo-steps-of-a-script-tab-that-is-closed.patch))
- A recipe is always saved into the set you opened, also if you swap the item in your hand with a hotbar
  key. ([0064](../nodeworks-patches/patches/0064-Save-a-recipe-into-the-set-it-was-opened-from.patch))
- The same goes for the card in a Card Programmer and the Link Crystal in a Portable Inventory Terminal. ([0058](../nodeworks-patches/patches/0058-Don-t-copy-a-card-or-crystal-into-another-programmer-or-terminal.patch))
- A filter you typed in a Breaker, Placer or User is kept when you click another button right after. ([0060](../nodeworks-patches/patches/0060-Keep-every-setting-a-click-in-a-device-s-screen-sends.patch))
- Scrolling an amount up from 1 with Shift or Ctrl goes to 10 or 64. ([0079](../nodeworks-patches/patches/0079-Scroll-a-count-to-round-numbers-and-up-with-Shift-on-a-Mac.patch))
- Shift + scroll changes an amount in both directions on a Mac too. ([0079](../nodeworks-patches/patches/0079-Scroll-a-count-to-round-numbers-and-up-with-Shift-on-a-Mac.patch))
- Lists scroll with a trackpad and with a scroll sensitivity below 100%. ([0119](../nodeworks-patches/patches/0119-Scroll-lists-with-a-slow-wheel-or-a-trackpad.patch))
- Fields for a whole number take calculations such as `13*7`, and `k`, `m`, `b` and `t` for thousand, million,
  billion and trillion. The result shows while you type. ([0071](../nodeworks-patches/patches/0071-Work-out-calculations-typed-into-a-number-field.patch))
- Terminals, Crafting CPUs and Monitors shorten large counts the same way, up to quintillions: `6.4B`, `1.2T`. ([0109](../nodeworks-patches/patches/0109-Shorten-counts-past-the-billions.patch))
- Enter on the numpad works wherever Enter does. ([0067](../nodeworks-patches/patches/0067-Let-the-numpad-s-Enter-confirm-wherever-Enter-does.patch))
- Craft trees and the Diagnostic Tool can show long network, handler and item names. ([0103](../nodeworks-patches/patches/0103-Send-long-names-to-the-client-without-a-disconnect.patch))

## Scripts

- Text in a script stays as you wrote it, such as `"minecraft:string"` or `"Status: OK"`. ([0080](../nodeworks-patches/patches/0080-Leave-strings-alone-when-taking-type-annotations-out-of-a-script.patch))
- Loops can go over Lua's own iterators, such as `for word in text:gmatch("%a+") do`. ([0081](../nodeworks-patches/patches/0081-Let-scripts-loop-over-Lua-s-own-iterators.patch))
- `network:find` finds one variant of an item, such as one potion, also behind other variants. ([0092](../nodeworks-patches/patches/0092-Move-find-and-count-only-the-variant-of-an-item-a-script-asks-for.patch))
- The time limit applies to every function in a script. ([0052](../nodeworks-patches/patches/0052-Stop-every-script-function-that-takes-too-long.patch))
- Messages about functions that took too long are shortened. ([0045](../nodeworks-patches/patches/0045-Keep-a-terminal-usable-after-a-long-handler-timed-out.patch))
- What a script doesn't take of a Breaker's drops goes into your network. ([0051](../nodeworks-patches/patches/0051-Keep-a-Breaker-s-drops-when-a-script-handles-them.patch))
- `network:shapeless` checks for room first, keeps the data of its ingredients and gives back empty bottles
  and buckets. ([0053](../nodeworks-patches/patches/0053-Don-t-lose-items-in-network-shapeless.patch))
- `network:insert` checks for the exact item and follows Storage Card filters when it looks for room. ([0093](../nodeworks-patches/patches/0093-Only-start-an-insert-of-all-or-nothing-that-can-be-finished.patch))
- `network:insert` counts a tank with two Storage Cards once. ([0093](../nodeworks-patches/patches/0093-Only-start-an-insert-of-all-or-nothing-that-can-be-finished.patch))
- When `network:insert` has to undo a move, it takes back exactly what it put in. ([0043](../nodeworks-patches/patches/0043-Undo-a-refused-insert-without-taking-other-items-along.patch))
- `card:insert` looks for room for the crafted item with its data. ([0093](../nodeworks-patches/patches/0093-Only-start-an-insert-of-all-or-nothing-that-can-be-finished.patch))
- `insert` into some slots of a block, such as `card:slots(1, 2):insert(items)`, checks for room before it takes
  anything out of storage. ([0093](../nodeworks-patches/patches/0093-Only-start-an-insert-of-all-or-nothing-that-can-be-finished.patch))
- `insert` only counts items that a block gives out, so not the fuel at the bottom of a
  furnace. ([0093](../nodeworks-patches/patches/0093-Only-start-an-insert-of-all-or-nothing-that-can-be-finished.patch))
- `network:insert` only drains as much fluid as your tanks take, also with an ME network among
  them. ([0093](../nodeworks-patches/patches/0093-Only-start-an-insert-of-all-or-nothing-that-can-be-finished.patch))
- `card:findEach` and `card:count` can look for one variant of an item, such as one
  potion. ([0092](../nodeworks-patches/patches/0092-Move-find-and-count-only-the-variant-of-an-item-a-script-asks-for.patch))
- `card:find` with a filter for several fluids gives the first one with its own amount. ([0094](../nodeworks-patches/patches/0094-Count-one-fluid-when-a-script-finds-one-behind-a-card.patch))
- Observer Cards on different sides of a block each read the energy of their own side. ([0114](../nodeworks-patches/patches/0114-Read-the-energy-of-each-side-of-a-block.patch))
- The message that items can't go back into the storage they are in names the call that tried it. ([0115](../nodeworks-patches/patches/0115-Name-the-call-that-can-t-move-items-back-into-the-network.patch))
- `network:count` counts the items on every side of a block with several Storage Cards. ([0099](../nodeworks-patches/patches/0099-Count-a-block-with-several-Storage-Cards-once-with-the-items-of-every-side.patch))
- Scripts that look for one variant of an item, such as one potion, only move that variant. ([0092](../nodeworks-patches/patches/0092-Move-find-and-count-only-the-variant-of-an-item-a-script-asks-for.patch))
- What a script finds in network storage is moved from every storage that has
  some. ([0074](../nodeworks-patches/patches/0074-Move-what-a-script-found-from-everywhere-it-is-stored.patch))
- An importer's round robin has two more modes. `:roundrobin(8, "lazy")` gives each target what fits and moves on,
  `:roundrobin(8, "forced")` waits until each target has its full share. Both share out evenly, also when items arrive
  a few at a time. ([0087](../nodeworks-patches/patches/0087-Add-a-lazy-and-a-forced-round-robin-to-the-importer.patch))
- Stockers can keep fluids in stock. ([0073](../nodeworks-patches/patches/0073-Keep-a-fluid-in-stock-with-a-stocker.patch))
- A stocker doesn't craft a fluid its target has no room for. ([0077](../nodeworks-patches/patches/0077-Don-t-craft-again-what-there-is-no-room-for.patch))
- A stocker first uses up the items it crafted that didn't fit into its target. After a craft
  that network storage had no room for, it waits until there is. ([0077](../nodeworks-patches/patches/0077-Don-t-craft-again-what-there-is-no-room-for.patch))
- `network:shapeless` takes tags as ingredients. ([0075](../nodeworks-patches/patches/0075-Let-network-shapeless-take-any-item-of-a-tag.patch))
- Presets take turns instead of all running on the same tick. ([0014](../nodeworks-patches/patches/0014-Stagger-presets-and-keep-the-scheduler-fair.patch))
- A stocker that has waited a minute for a free CPU says so, once. ([0018](../nodeworks-patches/patches/0018-Say-once-when-a-stocker-has-waited-a-minute-for-a-CPU.patch))

## Performance

- Each network keeps a shared count of its storage. It is refreshed every second, or faster while someone has
  a terminal open. ([0027](../nodeworks-patches/patches/0027-Keep-count-of-a-network-s-storage-and-decide-from-it.patch))
- Storage Meters and stockers use that shared count. ([0027](../nodeworks-patches/patches/0027-Keep-count-of-a-network-s-storage-and-decide-from-it.patch))
- Crafts are checked against that count before storage is searched. ([0028](../nodeworks-patches/patches/0028-Plan-a-craft-from-the-network-s-counts-and-read-storage-once.patch))
- Stockers wait before they try a failed craft again, and don't plan anything while every CPU is busy. ([0015](../nodeworks-patches/patches/0015-Stop-stockers-from-replanning-crafts-that-can-t-start.patch))
- Stockers only count the items they are looking for. ([0016](../nodeworks-patches/patches/0016-Look-only-at-the-items-asked-for-when-counting-or-moving.patch))
- A change to one network only makes that network look for its blocks again. ([0030](../nodeworks-patches/patches/0030-Keep-the-walked-network-until-something-in-it-changes.patch))
- Looking for a network's blocks goes through each group of storage blocks once. ([0019](../nodeworks-patches/patches/0019-Search-each-storage-cluster-once-per-network-walk.patch))
- Processing Sets are read once and remembered until they change. ([0009](../nodeworks-patches/patches/0009-Decode-each-Processing-Set-once.patch))
- Export Chests with nothing to do use the shared count. ([0010](../nodeworks-patches/patches/0010-Make-idle-Export-Chests-nearly-free.patch))
- Planning a craft remembers the crafting recipes it already looked up. ([0013](../nodeworks-patches/patches/0013-Cache-crafting-recipe-lookups-while-planning.patch))
- Planning a craft reads storage once. ([0028](../nodeworks-patches/patches/0028-Plan-a-craft-from-the-network-s-counts-and-read-storage-once.patch))
- Moving or crafting an item goes straight to that item. ([0016](../nodeworks-patches/patches/0016-Look-only-at-the-items-asked-for-when-counting-or-moving.patch))
- Counting an item reads what is in a slot without copying the stack. ([0016](../nodeworks-patches/patches/0016-Look-only-at-the-items-asked-for-when-counting-or-moving.patch))
- Counting an item in an AE2 network looks it up directly. ([0016](../nodeworks-patches/patches/0016-Look-only-at-the-items-asked-for-when-counting-or-moving.patch))
- A Sophisticated Storage controller is read one storage at a time. ([0029](../nodeworks-patches/patches/0029-Read-a-storage-controller-one-storage-at-a-time.patch))
- Saving the world reuses the saved form of recipe sets and cards until they change. ([0084](../nodeworks-patches/patches/0084-Encode-a-card-s-data-for-saving-only-when-it-changed.patch))
- A new count on a Storage Meter or Monitor doesn't make the game save the chunk again. ([0085](../nodeworks-patches/patches/0085-Don-t-save-a-chunk-again-for-the-count-a-block-shows.patch))
- With a rule for many items, a Transfer Card that exports remembers what the block in front of it refuses and offers it less often, but at least every
  30 seconds. It searches for about a tenth of a millisecond per tick and then goes on in the next one. ([0086](../nodeworks-patches/patches/0086-Offer-what-is-refused-less-often-and-limit-a-Transfer-Card-s-search-per-tick.patch))
- A Transfer Card that imports has the same limits. A round-robin over many Storage Cards goes on where it stopped,
  too. ([0086](../nodeworks-patches/patches/0086-Offer-what-is-refused-less-often-and-limit-a-Transfer-Card-s-search-per-tick.patch))
- A Processing Handler's recipe list looks up the network once. ([0024](../nodeworks-patches/patches/0024-Look-up-the-network-once-for-a-handler-s-recipe-list.patch))

## Servers

- A server can limit how much Transfer Cards move per run and how often they run. ([0112](../nodeworks-patches/patches/0112-Let-a-server-limit-what-Transfer-Cards-move-and-how-often-they-run.patch))
- A server can set how many recipes in a row a craft can need, and how many steps it can take to plan. ([0113](../nodeworks-patches/patches/0113-Let-a-server-set-how-far-a-craft-is-planned.patch))
- Card names can end in a number of any length. ([0032](../nodeworks-patches/patches/0032-Allow-any-number-at-the-end-of-a-card-s-name.patch))
- Filters can have up to four `$item:` prefixes in a row. ([0017](../nodeworks-patches/patches/0017-Limit-how-deep-filter-prefixes-nest.patch))
- A regex rule that takes far too long to check matches nothing. ([0096](../nodeworks-patches/patches/0096-Stop-a-filter-pattern-that-would-never-finish.patch))
- A handler's settings can only be changed by a player who has its screen open. ([0026](../nodeworks-patches/patches/0026-Only-change-a-Handler-from-its-own-open-GUI.patch))
- Dedicated servers don't load client code for Processing Sets. ([0021](../nodeworks-patches/patches/0021-Keep-client-types-out-of-ProcessingSet.patch))

---

How the patches work is explained in [DEVELOPMENT.md](DEVELOPMENT.md).
