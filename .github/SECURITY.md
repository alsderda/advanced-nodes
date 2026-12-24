# Security

Nodeworks lets players write scripts that run on the server. A mistake in the mod could therefore let a
player do things on a server that they shouldn't be able to.

## Reporting a problem

**Please don't open a public issue.** Report it privately with
[Report a vulnerability](https://github.com/alsderda/advanced-nodes/security/advisories/new) on GitHub. Only
you and the maintainer can see it.

Include the versions of Advanced Nodes, Nodeworks and NeoForge, the steps or the script that shows the
problem, and what someone could do with it. Please keep it private until a fix is released.

Also report it here if it may come from Nodeworks itself. Advanced Nodes changes parts of Nodeworks, so
that has to be checked first.

## What to report privately

- A script that gets out of its sandbox: it reads or writes files, connects to the internet, or runs
  commands or Java code
- A script, or anything a player's game sends, that crashes or freezes the server
- A way to use or change a network, a terminal or a script that the player has no access to

Anything else, such as a script that gives a wrong result, is a normal
[bug report](https://github.com/alsderda/advanced-nodes/issues/new/choose). If you aren't sure, report it privately.

## Supported versions

Only the newest [release](https://github.com/alsderda/advanced-nodes/releases) gets security fixes.
