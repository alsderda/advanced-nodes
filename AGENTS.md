# Notes for AI agents

Advanced Nodes is a NeoForge add-on for the alsderda fork of Nodeworks. How to build and test it, and how it
works: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Working with the fork

- **Fork stays independent:** it must run without Advanced Nodes and gets no hooks or API for it. Change its
  behaviour only through Mixins in this repo. Item movement, execution and recovery stay in Nodeworks.
- **Never bundle Nodeworks.** It is a required dependency.
- **Startup check:** when a Mixin targets a new class or member of the fork, add it to `ForkCheck.kt`.
- **Fork revision:** build against the tested one. When it changes, update `nodeworks_fork_revision` in
  `gradle.properties` and `FORK_REVISION` in `BuildInfo.kt`.
- **Upstream Nodeworks:** never open or touch a PR or issue there unless the owner says so.

## Code and docs

- **Saved data:** existing worlds must keep loading. Don't rename ids or saved keys without a migration.
- **In-game guide:** update its page in `src/main/resources/assets/nodeworks/nodeworksguide/advanced_nodes/` when a
  feature changes.
- **README:** keep it short. Details go in the in-game guide or `docs/`. No plan files or
  lists of what was or wasn't tested in the repo; test results go in the PR.
- **Comments:** write only what the code can't say: why a choice was made, gotchas, the quirk that forced a
  workaround. No restating the code, no issue numbers or history.

## Pull requests

- **Version:** plain numbers only, never alpha or beta. A PR that changes the mod raises the patch number in
  `mod_version` (`gradle.properties`) by 1; never the minor or major unless the owner says so.
- **Checks:** run the unit tests, and the smoke server twice (fresh world, then reload) for changes to the mod. There
  is no CI yet.
- **Titles:** conventional commit titles in plain language, e.g. `fix(terminal): saved recipes show up right away`.
- **Body:** the problem in a sentence or two, then how you fixed it. End with the model and harness that did the work.
- **Evidence:** UI changes need before/after screenshots, uploaded to the PR and never committed.
- **Scope:** one request is one PR. Split it only when the owner asks.
