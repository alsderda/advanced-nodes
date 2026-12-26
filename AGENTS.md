# Notes for AI agents

Advanced Nodes is a NeoForge add-on for the official Nodeworks, one exact version of it. Build and test commands, and
how the Nodeworks patches work: [docs/DEVELOPMENT.md](docs/DEVELOPMENT.md).

## Nodeworks

- **Keep the two kinds of changes apart.** A fix or performance improvement to Nodeworks itself is a patch in
  `nodeworks-patches/patches`, one per fix. What the add-on's own features need is a Mixin in `src/main/java`.
- **Patches stand alone:** they never mention the add-on, so each could go to the original project as it is. They
  don't touch Nodeworks' guide pages either, those changes are in `guidebook/nodeworks`.
- **Config settings we add go in the add-on's config** (`AnServerConfig`, `AnClientConfig`), never in Nodeworks'. A
  patch only adds the value with its default to `ServerSafetySettings`.
- **Don't bundle Nodeworks:** our jar holds only the classes the patches change. Players install Nodeworks themselves.
- **New Nodeworks release:** follow the steps in docs/DEVELOPMENT.md.
- **Original Nodeworks:** never open or touch a PR or issue there unless the owner says so.

## Code and docs

- **Saved data:** don't rename ids or saved keys, or existing worlds lose them.
- **In-game guide:** update [the guide](guidebook/README.md) when players need to do something differently.
  Keep it short and practical. Leave out server configs, implementation details and patch history.
  On Nodeworks' own pages, put add-on and patch advice in a note starting with **Advanced Nodes**.
  Edit explanations of Nodeworks itself directly.
- **Changes to Nodeworks:** list every patch in [docs/NODEWORKS-CHANGES.md](docs/NODEWORKS-CHANGES.md), in words a
  player understands, with its number. Say what it does now, not what was wrong in Nodeworks.
- **README:** for players only, and short. Anything for developers goes in `docs/`, details in the in-game guide.
  No plan files or lists of what was or wasn't tested in the repo; test results go in the PR.
- **Comments:** write only what the code can't say: why a choice was made, gotchas, the quirk that forced a
  workaround. No restating the code, no issue numbers or history.

## Pull requests

- **Version:** leave `mod_version` (`gradle.properties`) alone. After a merge that changes the jar, a workflow raises
  the patch number and publishes a development build. Change the minor or major only when the owner says so; that
  version is then released as it is. Plain numbers only, never alpha or beta.
- **Checks:** PRs run the unit tests, the smoke server (fresh world, reload, with AE2) and the client check. Wait
  for them and fix what fails. Changes only to docs, README files or agent instructions skip CI.
- **Titles:** conventional commit titles in plain language, e.g. `fix(terminal): saved recipes show up right away`.
- **Body:** a `## Release notes` section first: what changes for players, in one or a few short bullet points. It is
  copied into the release. Leave it out if the jar doesn't change. Then `## Details`: the problem in a sentence or two
  and how you fixed it. End with the model and harness that did the work.
- **Evidence:** UI changes need before/after screenshots, uploaded to the PR and never committed.
- **Scope:** one request is one PR. Split it only when the owner asks.
