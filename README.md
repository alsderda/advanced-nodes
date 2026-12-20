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

- Nodeworks **fork** build with extension API 1 or newer. Upstream Nodeworks lacks
  the API, and the add-on refuses to load without it.
- NeoForge 26.1.2.109+, Kotlin for Forge 6.3+, GuideME (as for Nodeworks).
- Advanced Nodes does not bundle Nodeworks. Install both jars.

## Tested revision pair

| Repo | Revision |
| --- | --- |
| Nodeworks fork (`alsderda/nodeworks`, branch `t3/split-fixes-and-addon`) | `934d5bf` |
| Advanced Nodes | 70ec9c8 plus the upgrade rollback fix in this revision |

## Building

The add-on compiles against the fork's published jar, `damien.nodeworks:nodeworks-fork`
from Maven local.

```sh
# 1. In the Nodeworks fork checkout
sh ./gradlew :common:test :neoforge:build :neoforge:publishToMavenLocal

# 2. Here
./gradlew build            # compile, unit tests, jar
./gradlew runSmokeServer   # in-world checks, see below
```

Outputs:

- add-on jar: `build/libs/advanced-nodes-0.1.0-alpha.1.jar`
- fork jar: `neoforge/build/libs/nodeworks-0.11.3.jar` in the fork, also published as
  `~/.m2/repository/damien/nodeworks/nodeworks-fork/0.11.3/`

Bump `nodeworks_fork_version` in `gradle.properties` when the fork's version changes.

### Smoke server

`runSmokeServer` boots a dedicated server on a throwaway world in `run/smoke`, runs
in-world checks, and stops. They cover:

- CPU order
- set edits keeping tags
- storage and legacy-handler upgrades
- tag routing: resolution, duplicate tag claims, name bindings outranking tags,
  retag, removal, mode switches, handler removal

Look for `SMOKE RESULT: <n> passed, 0 failed` in the log.

Run it a second time without deleting `run/smoke/world` to check a reload: the first run
leaves a configured handler and storage behind. Delete `run/smoke/world` to start over.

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

## How it fits the fork

The add-on uses only the fork's extension API (`docs/extension-api.md` in the fork):

- **Tag routing.** A tag resolves to ordinary recipe ids. The handler reports them as
  rule-picked sets (`derivedSetNames`).
- **Claims.** Nodeworks's own claims come first:
  - a set bound by name on any Handler stays there
  - a Lua handler registered for a recipe name still wins at dispatch
  - one Handler per network owns a tag, and the first rule to pick a set keeps it
- **Refresh.** Resolutions are refreshed:
  - on the next tick after any change to an Advanced Processing Storage
  - every 2 s for everything else: chunks loading or unloading, bindings elsewhere,
    and reloads
- **Distributed** maps to the fork's `MachineDispatch` policy. **CPU order** uses
  `CpuSelection.setOrder`. Eligibility stays with Nodeworks.

## Verification status

What was checked for the tested pair:

- Fork: 358 unit tests, jar build, fork-only dedicated server start.
- Add-on: 32 unit tests, jar build, server start with both mods, 47 in-world checks including rejected placement recovery, plus
  4 reload checks. The dev client initialized both mods with NeoForge’s early loading window disabled.

Not yet verified in game:

- client screens, tag editor UI, textures and models
- a real craft through a tag-routed handler
- Distributed dispatch on real machines
- wireless (Receiver Antenna) networks
- reloading during a running job
- upgrading a copy of a real world from an earlier fork build
