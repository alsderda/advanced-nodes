# Notes for AI agents

Advanced Nodes is a NeoForge add-on for the official Nodeworks, one exact version of it. Build and test commands, and
how the Nodeworks patches work: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Nodeworks

- **Keep the two kinds of changes apart.** A fix or performance improvement to Nodeworks itself is a patch in
  `nodeworks-patches/patches`, one per fix. What the add-on's own features need is a Mixin in `src/main/java`.
- **Patches stand alone:** they never mention the add-on, so each could go to the original project as it is. They
  don't touch Nodeworks' guide pages either, those changes are in `guidebook/nodeworks`.
- **Don't bundle Nodeworks:** our jar holds only the classes the patches change. Players install Nodeworks themselves.
- **New Nodeworks release:** follow the steps in docs/DEVELOPMENT.md.
- **Original Nodeworks:** never open or touch a PR or issue there unless the owner says so.

## Code and docs

- **Saved data:** don't rename ids or saved keys, or existing worlds lose them.
- **In-game guide:** update its page in [guidebook/](guidebook/README.md) when a feature changes. On Nodeworks' own
  pages, what comes from the add-on or a patch goes in a note that starts with **Advanced Nodes**. Text about how
  Nodeworks itself works is edited without one.
- **Changes to Nodeworks:** list every patch in [docs/NODEWORKS-CHANGES.md](docs/NODEWORKS-CHANGES.md), in words a
  player understands, with its number. Say what it does now, not what was wrong in Nodeworks.
- **README:** for players only, and short. Anything for developers goes in `docs/`, details in the in-game guide.
  No plan files or lists of what was or wasn't tested in the repo; test results go in the PR.
- **Comments:** write only what the code can't say: why a choice was made, gotchas, the quirk that forced a
  workaround. No restating the code, no issue numbers or history.

## Pull requests

- **Version:** plain numbers only, never alpha or beta. A PR that changes the mod raises the patch number in
  `mod_version` (`gradle.properties`) by 1; never the minor or major unless the owner says so.
- **Checks:** run the unit tests, and for changes to the mod the smoke server twice (fresh world, then reload) and the
  client check. There is no CI yet.
- **Titles:** conventional commit titles in plain language, e.g. `fix(terminal): saved recipes show up right away`.
- **Body:** the problem in a sentence or two, then how you fixed it. End with the model and harness that did the work.
- **Evidence:** UI changes need before/after screenshots, uploaded to the PR and never committed.
- **Scope:** one request is one PR. Split it only when the owner asks.
