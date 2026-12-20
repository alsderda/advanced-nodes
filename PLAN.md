# Advanced Nodes alpha

Target the alsderda Nodeworks fork, starting from 1fc0cdd. Ship an independent NeoForge mod with a required dependency on a compatible fork build. Keep the fork usable alone. No dependency on upstream accepting #126–128, no new upstream PRs, and no rebasing away their combined conflict resolution.

## Ownership

| Fork work | Nodeworks fork | Advanced Nodes |
| --- | --- | --- |
| Through #5 | JEI, metadata, CPU feasibility, batching, busy waits and recovery | Consume the resulting recipe and handler contracts |
| #7, #8, #11 | Shared output collection, chest performance, recipe identity and Lua correctness | Reuse them |
| #13–17, #19 | Recipe cache, scheduling fairness, cluster traversal, retries, exact counts and wait diagnostics | Reuse them |
| #18 | Keep opt-in snapshots, live verification and AE2 integration together in the alpha. Splitting these would duplicate inventory and lifecycle code. | No separate stock counter |
| #9 | Generic recipe discovery, ordinary bindings, Lua priority | Advanced Processing Set with tags, Advanced Processing Storage with tag index and ordinary set support, Advanced Multi-Processing Handler with tag routing and suggestions |
| #10, #20 | Whole batches, capacity probes, priorities, rollback, recovery and a safe default dispatch path | Machine balancing policy and Distributed control for advanced handlers |
| #21 | CPU eligibility, byproducts, component matching, busy buffers and non-ticking chunks | Smallest fitting CPU first with speed tie-breaks |

## Extraction sequence

1. Build the fork independently, with no hooks or API for the add-on. Keep all item movement and execution authoritative in Nodeworks.
2. Build Advanced Nodes against a built fork jar and change the fork's behavior with add-on owned Mixins. Check for the fork's exact classes and members at startup, since the original mod can share its version number. Never bundle Nodeworks.
3. Move feature code, screens, payloads, guide text, assets and tests with their owners. Resolve tags to ordinary recipe identities. Respect explicit and Lua claims. Refresh bindings on edits, removal, unload and reload.
4. Provide data-preserving upgrades for existing sets and a documented transition for storage and handlers. Preserve legacy settings until migration. Migrate tagged storage on chunk load and loose inventory sets at login. Leave handler upgrades manual.
5. Remove obsolete fork UI, packets and policy implementations. Keep compatibility reads where needed. Record the tested pair of revisions and build instructions.

## Release checks

Build and test each repository. Check fork-only startup and combined startup, ordinary crafting, tag edits and duplicate claims, mixed set storage, wireless discovery, CPU fallback, distribution, reload during a job, and legacy migration. Report any unverified cases. Keep upstream submissions on hold until the maintainer has reviewed the three existing PRs.
