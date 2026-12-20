# Advanced Nodes

**0.1.0-alpha.1 is an experimental development build.** Use a disposable world or a backup copy. End-to-end gameplay and migration from real saves still need testing.

A NeoForge add-on for the alsderda Nodeworks fork (Minecraft 26.1.2). It holds the features
that used to be built into the fork:

- **Advanced Processing Set**: a Processing Set that can carry a recipe tag. Sneak + use
  opens the tag editor, which suggests tags already in use.
- **Advanced Processing Storage**: a Processing Storage that indexes those tags. It holds
  ordinary sets too and clusters with ordinary storage.
- **Advanced Multi-Processing Handler**:
  - **Tags mode**: takes every set with one tag, including sets added later.
  - **Distributed** shares batches across machines when enabled. Turn it off to fill one machine first, preferring idle machines.
- **Smallest-fitting CPU first**: crafts go to the smallest eligible Crafting CPU, the
  fastest among equal sizes. Set with `smallestCpuFirst` in
  `serverconfig/advanced_nodes-server.toml`; the default is on.
- **Advanced Upgrade Kit**: turns placed blocks into the Advanced versions in place.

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
| Nodeworks fork (`alsderda/nodeworks`, branch `t3/split-fixes-and-addon`) | `399713e` |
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

Output: `build/libs/advanced-nodes-0.1.0-alpha.1.jar`.

### Checks

```sh
J=-Pnodeworks_fork_jar=/path/to/nodeworks-0.11.3.jar
./gradlew build $J                     # unit tests
rm -rf run/smoke/world run/smoke/.mixin.out
./gradlew runSmokeServer $J            # fresh world: in-world checks with both mods
./gradlew runSmokeServer $J            # again: reload checks on the same world
scripts/fork-only-smoke.sh --fresh /path/to/nodeworks-0.11.3.jar   # fork alone, new world
scripts/fork-only-smoke.sh /path/to/nodeworks-0.11.3.jar           # fork alone, reload
```

`runSmokeServer` boots a dedicated server on a throwaway world in `run/smoke`, runs the
in-world checks and stops. Look for `SMOKE RESULT: <n> passed, 0 failed`. They cover:

- every Mixin target class loading with its Mixins applied
- CPU order, on and off
- set tooltips and set edits keeping tags
- storage and legacy-handler upgrades, the block entity type switch, and settings saved
  under the old keys
- tag routing: resolution, duplicate claims, name bindings outranking tags, retag,
  removal, mode switches, handler removal, claim labels, Diagnostic Tool lines
- the real `MachineBank` with Distributed on (spread) and off (fill first, early probe stop,
  no waiting for peers, overflow)
- on the second run: Advanced blocks reloading as Advanced with their settings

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

With Advanced Nodes installed, nothing changes on its own. Blocks are never replaced
without you doing it. To get the old behaviour back:

1. **Back up the world first.**
2. **Handlers.** Sneak and use an Advanced Upgrade Kit on each Multi-Processing Handler that used
   Tags mode or Distributed off. It becomes an Advanced Multi-Processing Handler and keeps:
   - facing, network and links
   - ticked recipes and Parallel
   - Tags mode with its tag, and Distributed off
3. **Storage.** Sneak and use a kit on each Processing Storage that holds tagged sets. It becomes
   an Advanced Processing Storage, and every set in it that carries an old tag becomes an
   Advanced Processing Set with the same recipe and tag. Untagged sets stay ordinary.
4. **Loose sets.** Craft a tagged set from your inventory with a name tag to make it
   Advanced. The old tag shows in the ordinary set's tooltip until then.

Instead of the kit, you can also craft an *unplaced* block with a kit.

A Handler in Tags mode resolves its tag only from sets in **Advanced** Processing
Storage. Upgrade the storage before expecting tagged sets to be picked up.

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

No access transformers are used. Item movement, execution and recovery stay in Nodeworks.

## Verification status

What was checked for the tested pair:

- Fork: 349 unit tests, jar build, fork-only server on a fresh world and on a reload, and
  fork-only on a world saved with Advanced Nodes (loads and saves, warns that
  `advanced_nodes` is missing).
- Add-on: 25 unit tests, jar build, 87 in-world checks on a fresh world and 33 on the reload,
  all Mixins applied (14 fork classes changed). The dev client started with both mods
  with NeoForge's early loading window off (`earlyWindowControl = false` in
  `run/config/fml.toml`).

Not yet verified in game:

- client screens, tag editor UI, textures and models; the client was not taken into a world
- a real craft through a tag-routed handler
- Distributed off with real machines and a real craft (checked on `MachineBank` directly)
- the Diagnostic Tool used on a block (checked through its hooks)
- wireless (Receiver Antenna) networks
- reloading during a running job
- upgrading a copy of a real world from an earlier fork build
