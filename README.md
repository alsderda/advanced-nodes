# Advanced Nodes

**0.1.0-alpha.4 is an experimental development build.** Use a disposable world or a backup copy. End-to-end gameplay and migration from real saves still need testing.

A NeoForge add-on for the alsderda Nodeworks fork (Minecraft 26.1.2). It holds the features
that used to be built into the fork:

- **Advanced Processing Set**: right-click to edit the recipe and tag together.
  Sneak + use clears the recipe and tag on the held stack.
- **Advanced Processing Storage**: a Processing Storage that indexes those tags. It holds
  ordinary sets too and clusters with ordinary storage.
- **Advanced Terminal** and **Advanced Wireless Terminal**: save the recipe in the crafting
  grid to an Advanced Instruction Storage on the network with one click. The Processing tab
  lays out a machine recipe (by hand or from JEI) with a recipe tag and saves it to Advanced
  Processing Storage. Both use blank sets from the player or the network.
- **Advanced Instruction Storage**: an Instruction Storage the Advanced Terminals write to.
- **Advanced Node**: a Node whose cards open their settings with a right-click in its screen,
  without taking them out. Advanced Nodes' own cards only fit here.
- **Crafting Card**: a Processing Handler for one machine in one card. Inputs go in and outputs
  come out on the side it touches. The **Advanced Crafting Card** can also handle recipes by
  tag, use a different side for each direction, and run several recipes at once with
  **Parallel**.
- **Advanced Transfer Card**: Insert, Extract or Stock between a block and the network, with the
  rule list, redstone and round-robin of the Export and Import Chests. Insert and Stock can also
  order crafts for listed items, only what storage lacks or always.
- **Stock Manager**: keeps craftable items in stock, in groups with their own amount, batch
  size and on/off switch. It uses no more Crafting CPUs at once than you allow. Its screen is
  the Inventory Terminal, with its layouts and sorting, and the groups right of the grid.
- **Advanced Broadcast Antenna**: a Broadcast Antenna that other mods also take for an AE2
  Wireless Access Point. Items that link to AE2 (Building Gadgets 2, the Logistics Networks
  wrench) then use the Nodeworks network's storage and crafting, within the antenna's range.
  Needs AE2 installed, nothing from it built.
- **Advanced Multi-Processing Handler**:
  - **Tags mode**: takes every set with one tag, including sets added later.
  - **Parallel** controls how recipes overlap. **Off** runs one recipe at a time for the
    whole handler. **Per Input Card** lets three input cards run three recipes at once,
    one per card. **On** lets recipes share input cards as before.
  - **Distributed** shares batches across machines when enabled. Turn it off to fill one machine first, preferring idle machines.
- **Smallest-fitting CPU first**: crafts go to the smallest eligible Crafting CPU, the
  fastest among equal sizes. Set with `smallestCpuFirst` in
  `serverconfig/advanced_nodes-server.toml`; the default is on.
- **Advanced Upgrade Kit** (netherite ingot and four celestine shards): turns placed blocks into the Advanced versions in place.
  Eight Processing Sets around one kit craft eight blank Advanced Processing Sets.

In-game docs are under *Advanced Nodes* in the Nodeworks guide.

## Requirements

- The alsderda Nodeworks **fork** (`alsderda/nodeworks`), at the tested revision below or a
  build with the same classes and members. Advanced Nodes changes the fork with its own
  Mixins, so it needs the fork's exact class layout. At startup it checks every class and
  member its Mixins touch and refuses to load with a clear message if one is missing.
  Upstream Nodeworks is not supported.
- NeoForge 26.1.2.109+, Kotlin for Forge 6.3+, GuideME (as for Nodeworks).
- Advanced Nodes does not bundle Nodeworks. Install both jars.

The fork needs nothing from Advanced Nodes and runs fine without it.

## Tested revision pair

| Repo | Revision |
| --- | --- |
| Nodeworks fork (`alsderda/nodeworks`, branch `t3/split-fixes-and-addon`) | `c86bb58` |
| Advanced Nodes | this revision |

## Building

The add-on compiles against a built fork jar. Nothing is published to Maven.

```sh
# 1. In the Nodeworks fork checkout
sh ./gradlew :common:test :neoforge:build
#    -> neoforge/build/libs/nodeworks-0.11.3.jar

# 2. Here, pointing at that jar
./gradlew build -Pnodeworks_fork_jar=/path/to/nodeworks/neoforge/build/libs/nodeworks-0.11.3.jar
```

The jar path comes from, in order: the `NODEWORKS_FORK_JAR` environment variable, the
`nodeworks_fork_jar` Gradle property (`-P`, `~/.gradle/gradle.properties`, or this repo's
`gradle.properties`, whose default is `../nodeworks/neoforge/build/libs/nodeworks-0.11.3.jar`).
The build stops with a message if the file is missing. Use the full jar, not `-slim.jar`.

When the fork changes, rebuild its jar, update `nodeworks_fork_revision` in
`gradle.properties` and `FORK_REVISION` in `BuildInfo.kt`, and run the checks below.

Output: `build/libs/advanced-nodes-0.1.0-alpha.4.jar`.

### Checks

```sh
J=-Pnodeworks_fork_jar=/path/to/nodeworks-0.11.3.jar
./gradlew build $J                     # unit tests
rm -rf run/smoke/world run/smoke/.mixin.out
./gradlew runSmokeServer $J            # fresh world: in-world checks with both mods
./gradlew runSmokeServer $J            # again: reload checks on the same world
                                       # add -Pae2 to load AE2 and check the antenna with it
scripts/fork-only-smoke.sh --fresh /path/to/nodeworks-0.11.3.jar   # fork alone, new world
scripts/fork-only-smoke.sh /path/to/nodeworks-0.11.3.jar           # fork alone, reload
```

`runSmokeServer` boots a dedicated server on a throwaway world in `run/smoke`, runs the
in-world checks and stops. Look for `SMOKE RESULT: <n> passed, 0 failed`. They cover:

- every Mixin target class loading with its Mixins applied
- CPU order, on and off
- survival mining speed, tool tier and actual block drops for the advanced blocks
- set tooltips and set edits keeping tags
- the Advanced Terminal saving crafting and processing recipes, refusing bad ones, and ordering a
  recipe saved while it is open
- configuring cards inside an Advanced Node, and dropping the edit when the card is gone
- in a running network: the Advanced Transfer Card's modes, rules, redstone and round-robin, and it ordering a real craft
- in a running network: real crafts through a Crafting Card, and through an Advanced one by
  tag in a furnace, using two sides, and two crafts at once with Parallel
- in a running network: the Stock Manager's groups, its CPU limit and the problems it reports
- in a running network: crafts taking their ingredients at the start, and giving them back when
  cancelled or when their CPU breaks
- the Advanced Broadcast Antenna's upgrade, range and screen, and with `-Pae2` its items, fluids,
  crafts and links through AE2's interfaces
- storage, terminal, node and legacy-handler upgrades, the block entity type switch, and settings saved
  under the old keys
- tag routing: resolution, duplicate claims, name bindings outranking tags, retag,
  removal, mode switches, handler removal, claim labels, Diagnostic Tool lines
- the real `MachineBank` with Distributed on (spread) and off (fill first, early probe stop,
  no waiting for peers, overflow)
- on the second run: Advanced blocks reloading as Advanced with their settings, and a Stock
  Manager's order finishing without being placed twice

The smoke server also writes every class a Mixin changed to `run/smoke/.mixin.out`, so you
can inspect what applied with `javap`.

`scripts/fork-only-smoke.sh` starts the fork jar with Advanced Nodes left off the mod
list, waits for the world, then stops it with SIGTERM so it saves. It fails if
`advanced_nodes` was loaded.

## Moving from a fork build that had tags built in

Fork builds before `934d5bf` had recipe tags, Tags mode and Distributed built in. The
current fork keeps their saved data but no longer uses it:

- A Multi-Processing Handler saved in **Tags mode** sits **idle**. Its GUI counter says so,
  and the Diagnostic Tool shows the old tag. Its ticked recipes are kept.
- A Handler saved with **Distributed off** spreads batches as usual.
- Processing Sets keep their old `recipeTag` data, and work as untagged sets.

**Back up the world before installing both jars.** Test on a copy. Once converted,
blocks and items use Advanced Nodes IDs. Restore the backup to return to the old build.

1. **Storage converts automatically.** When a chunk loads, Processing Storage containing
   an ordinary Processing Set with a legacy recipe tag becomes Advanced Processing Storage.
   Only those tagged sets become Advanced Processing Sets. Their slots, stack counts,
   recipes and tags stay intact. Other storage in the same cluster stays ordinary.
   The server processes up to 32 queued blocks per tick and logs each upgrade.
2. **Loose sets** in your inventory and Ender Chest convert on login. Other inventories
   are not scanned. For a tagged set in a chest, move it into your inventory and log
   back in. Crafting new Advanced Sets (eight Processing Sets around an
   Advanced Upgrade Kit) gives blank sets, so it does not carry a recipe over.
3. **Handlers stay as they are.** Craft an Advanced Multi-Processing Handler and select
   the existing tag, or use an Advanced Upgrade Kit on the old handler to retain its
   links, channels, recipe selections, Parallel, Tags and Distributed settings.

## How it works

Advanced Nodes changes the fork with NeoForge Mixins declared in
`advanced_nodes.mixins.json`. The fork has no hooks for it.

- **Blocks and item.** The Advanced blocks and set are instances of the fork's own classes,
  registered under `advanced_nodes` ids. A Mixin on each block entity's constructor gives it
  Advanced Nodes' block entity type when its block is the Advanced one, so it saves and
  reloads as Advanced. The Advanced state (Tags mode, tag, Distributed) sits in a Mixin field,
  saved under the same keys older fork builds used.
- **Tag routing.** A tag resolves to ordinary recipe ids. Advanced Nodes keeps its tag
  claims in its own registry and merges them below the fork's `BlockHandlerRegistry`:
  - a set bound by name on any Handler stays there
  - a Lua handler registered for a recipe name still wins at dispatch
  - one Handler per network owns a tag, and the first rule to pick a set keeps it
- **Refresh.** Resolutions are refreshed on the next tick after any change to an Advanced
  Processing Storage, and every 2 s for everything else: chunks loading or unloading,
  bindings elsewhere, and reloads.
- **Distributed off.** While an Advanced handler with Distributed off dispatches, Mixins on
  `BlockProcessingHandler` and `MachineBank` order idle machines first, fill one machine
  before the next, stop probing once enough fits, and skip waiting for peers.
- **CPU order.** A Mixin on `CpuSelection.select` swaps its order for smallest fitting first
  while `smallestCpuFirst` is on. Eligibility stays with Nodeworks.
- **Crafting Cards.** A card owns an ordinary Processing Handler that is never placed. It is
  registered under a position no block can have, and Mixins on the CPU's handler lookup and on
  `NetworkDiscovery` answer for that position: the handler, and a network with just its
  machine. Nodeworks does the rest. Cards on one machine share its job reservation, which is
  saved under the machine's position.
- **Stock Manager.** It orders like a Craft Requester. What it has running is read from the
  plans on the CPUs, which name the block that ordered them, so a reload doesn't order twice.
  Two Stock Managers on one network don't know about each other's items. It opens Nodeworks'
  own Inventory Terminal menu and screen. Mixins limit the grid to craftable items without a
  group, give it the room of the crafting grid and player inventory, and add the groups at its right.
- **Ingredients.** Nodeworks plans a craft with stored items but takes them only after the
  pull's delay, up to 16 seconds on a CPU without cooling, so two crafts could count on the
  same items and one failed. A Mixin on `CpuOpExecutor` collects them when the craft starts.
  The delay stays the same. This holds for every craft on the network, and a pull saves that it
  is collected, so a reload doesn't take its items twice.

No access transformers are used. Item movement, execution and recovery stay in Nodeworks.

## Verification status

What was checked for the tested pair:

- Fork at `399713e` (`c86bb58` only changes guide texts): 349 unit tests, jar build, and a
  world saved with Advanced Nodes loading without it (warns that `advanced_nodes` is missing).
- Fork at `c86bb58`: fork-only server on a fresh world and on a reload.
- Advanced Nodes: 46 unit tests, 317 fresh-world checks and 68 checks on each of two reloads.
- In a disposable client world, the inline tag field completed `sm` to `smelting` with Tab.
  The server saved the tag on close. A newly placed Advanced Handler switched from Recipes
  to Tags and saved a selected tag.

- In a disposable client world with AE2 26.1.13-beta, Building Gadgets 2 26.1.2.4 and Logistics
  Networks 1.14.0: a gadget and a wrench linked in the antenna's screen, the gadget built from
  the network, and the wrench took items and had some crafted.

Not yet verified in game:

- the screens of the Advanced Terminals, Advanced Node, cards and Stock Manager in a client
- JEI interaction with the tag field and suggestions from a linked Portable Inventory Terminal
- a real craft through a tag-routed handler
- Distributed off with real machines and a real craft (checked on `MachineBank` directly)
- the Diagnostic Tool used on a block (checked through its hooks)
- wireless (Receiver Antenna) networks
- reloading while a machine works on a job (a crafting-table job was reloaded)
- upgrading a copy of a real world from an earlier fork build
