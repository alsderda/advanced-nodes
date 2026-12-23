---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_storage_meter
  title: Advanced Storage Meter
description: a Storage Meter that also watches fluids
item_ids:
- advanced_nodes:advanced_storage_meter
---

# Advanced Storage Meter

<BlockImage id="advanced_nodes:advanced_storage_meter" scale="4" />

A <ItemLink id="storage_meter" /> that can watch a fluid too. It gives a redstone signal while
the network holds less than the amount you set.

Right-click it with an item to watch that item, and with an empty hand to open it. There you can
also click the slot with an item, shift-click one in your inventory, or drag an item or a fluid
from JEI. Clicking the slot with an empty hand clears it.

## Fluids

For a bucket, the button next to the slot switches to the fluid inside. The meter then counts what
the tanks with a Storage Card hold, and the amount is in mB. A bucket is 1000 mB. The same button
switches back to the bucket, if the fluid has one.

Nodeworks has no recipes that make a fluid, so Autocraft only works for items. Use the redstone
signal to start a pump or a machine instead.

The channel limits which Storage Cards count. With none set all of them do.

<Recipe id="advanced_nodes:advanced_storage_meter" />
