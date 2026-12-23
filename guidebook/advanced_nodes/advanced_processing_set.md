---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_processing_set
  title: Advanced Processing Set
categories:
  - advanced_nodes_autocrafting
description: a Processing Set with a recipe tag
item_ids:
- advanced_nodes:advanced_processing_set
---

# Advanced Processing Set

<ItemImage id="advanced_nodes:advanced_processing_set" scale="2" />

Craft eight <ItemLink id="processing_set" /> around an
[Advanced Upgrade Kit](./advanced_upgrade.md) to get eight blank Advanced Sets.
Use a Set to edit its recipe as usual.

<Recipe id="advanced_nodes:advanced_processing_set" />

## Fluids

Right-click a slot with a filled bucket to enter its fluid as an input or output, or let JEI's
**+** do it. Amounts are in mB, a bucket is 1000 mB.

The Crafting CPU takes the fluid out of the network's tanks (tanks with a Storage Card), fills the
machine and brings fluids the machine makes back into the tanks. Every started 1000 mB takes one
space in the CPU, as much as one item. When no tank has room for a result, it waits in the CPU.

**Substitutions** and **Metadata: Any** work for fluids too. JEI's **+** remembers the tag of an
input that takes several fluids, and with Substitutions on any of them is used. With Metadata: Any
an input also takes the fluid with other data, such as a different potion. Different fluids are
never mixed for one recipe.

Order a fluid like an item: in a terminal, in the [Stock Manager](./stock_manager.md), or with an
[Advanced Transfer Card](./advanced_transfer_card.md) or
[Advanced Storage Meter](./advanced_storage_meter.md).

## Recipe tags

Right-click the Set. In the **Tag** field below Timeout, type a name like
`smelting` and press **+**, or pick a suggestion. Use letters, numbers,
`_` or `-`. Tags are saved in lowercase.

Suggestions come from Sets you carry and the network linked to your
<ItemLink id="portable_inventory_terminal" />. A **?** means the network
is out of reach or missing. You can still type a tag.

Put the Set in [Advanced Processing Storage](./advanced_processing_storage.md)
and select its tag on an [Advanced Handler](./advanced_multi_processing_handler.md).
Ordinary storage ignores tags.

Right-click the field to clear just the tag. **Sneak + use clears the recipe and tag on the whole stack.** To keep the recipe and return to
an ordinary Set, craft it with paper.
