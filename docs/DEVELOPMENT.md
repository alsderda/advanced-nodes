# Development

```sh
./gradlew build            # jar in build/libs, named after the commit, runs the unit tests
./gradlew runClient        # play it

rm -rf run/smoke/world
./gradlew runSmokeServer   # in-game checks on a fresh world
./gradlew runSmokeServer   # again: checks after a reload

./gradlew runClientCheck   # loads every class the Mixins and patches change, on a client
```

The checks are in `src/smoke`, a small mod only the smoke server loads. The server stops by itself
and prints `SMOKE RESULT: <n> passed, 0 failed`. Add `-Pae2` for the AE2 checks and `-Pcurios` for worn terminals. The build
needs git, and downloads Nodeworks the first time. With the jars of Apothic Enchanting or Mystical Agriculture (and the
mods they need) in `run/smoke/mods`, the tools' enchantments are checked with those too.

Four of the checks build random networks and look for lost items and fluids, wrong counts, cards that stop too early
and items lost at a terminal. They use the same networks every time, so they never fail by chance. To hunt for bugs in
new ones:

```sh
./gradlew runSmokeServer -Prandom=600    # only these four, for 600 seconds
./gradlew runSmokeServer -Pseed=1234     # only the network with the seed a failure names
```

A server never loads screens or the JEI plugin, so changes to those are only checked by
`runClientCheck`. It opens a window for a moment, prints `Client check: passed` and stops by itself.
A Mixin that hits several calls says how many with `require`, or a missed one goes unnoticed.

Texts go in `assets/advanced_nodes/lang/en_us.json`, read with `text`, `tr` or `trLines`. A unit test
finds missing ones. Another checks that Nodeworks still has the texts the add-on looks for.

## Checking a packaged jar

Run `scripts/check-jar.sh path/to/advanced-nodes.jar` with Java 25 and a display (or prefix it with
`xvfb-run --auto-servernum` on headless Linux). The development build checks the jar before
publishing it. The script recreates `build/packaged-server` and `build/packaged-client` each time.

NeoForge's development launcher runs the fresh-world smoke checks and the client class check.
Only the smoke mod loads from build outputs. The add-on, official Nodeworks and Kotlin for Forge
load from the mods folder, along with GuideME and JEI on the client. The patches must load
from inside the add-on jar.

## PR checks and development builds

[PR checks](../.github/workflows/pr.yml) skip changes confined to docs, README files and agent instructions.
Changes to the in-game guide still run all checks. The jar of the PR’s
newest commit is under **Artifacts** on the run's page, named `advanced-nodes-PR#<PR>-#<number of commits>.jar`.
GitHub only lets you download it when you're signed in.

After a merge into `main` that changes the jar, [development-build.yml](../.github/workflows/development-build.yml)
raises the patch number and publishes a pre-release. A version the PR set itself is released as it is.
The release text is the `## Release notes` section of the PR, or its title without one.
What counts as changing the jar is listed in `scripts/development-build.sh`.

## Two kinds of changes to Nodeworks

| | Where | How it works |
|---|---|---|
| Fixes and performance | `nodeworks-patches/patches`, one patch per fix | Patched classes replace Nodeworks' own at startup |
| The add-on's features | `src/main/java/.../mixin` | Mixins, applied on top of the patched classes |

The build applies the patches to Nodeworks' source, runs its build and unit tests, and packs the
classes that differ from the official jar into a small jar nested in ours. Players still install the
official Nodeworks. Any other build of it is refused, since the replaced classes have to match.

## Changing the guide

The add-on's own pages are in `guidebook/advanced_nodes`. `./gradlew runGuide` opens the guide at
startup, and shows changes to these pages as you save them.

What we change on Nodeworks' pages is in `guidebook/nodeworks`, one diff per page. Edit those pages
in the workspace below, under `guidebook/`.

## Changing a patch or a Nodeworks guide page

```sh
scripts/nodeworks-patches.sh edit   # Nodeworks in nodeworks-patches/workspace, one commit per patch
# change, add, reorder or drop commits there
scripts/nodeworks-patches.sh save   # writes the commits back as patches and guide diffs
rm -rf nodeworks-patches/workspace
```

Then update the list for players, [NODEWORKS-CHANGES.md](NODEWORKS-CHANGES.md). It links every patch by
number and file name, and both change when patches are added or dropped in between.

A patch can add a Mixin on another mod, in a Mixin config of its own. List that config in the add-on's
`neoforge.mods.toml` too: the game reads Nodeworks' list from the official jar, which doesn't have it.

## Moving to a new Nodeworks release

1. Set `nodeworks_version` and `nodeworks_commit` (the "bump version" commit of the release) in
   `gradle.properties`, and the version in the README.
2. Delete the patches the release already contains, and their lines in
   [NODEWORKS-CHANGES.md](NODEWORKS-CHANGES.md). Update its links after `save`.
3. Run `edit`, solve conflicts as in a rebase (`git am --continue`), then `save`. Guide changes that
   no longer fit are left as `.rej` files next to the page.
4. Build, and fix Mixins that no longer apply.
