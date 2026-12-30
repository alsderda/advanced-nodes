---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_storage_meter
  title: Advanced Storage Meter
categories:
  - advanced_nodes_devices
description: signals low item or fluid levels
item_ids:
- advanced_nodes:advanced_storage_meter
---

# Advanced Storage Meter

<BlockImage id="advanced_nodes:advanced_storage_meter" scale="4" />

Emits redstone below the amount you set. Keep the <ItemLink id="network_controller" /> loaded for a signal.

- Right-click with an item or drag an item or fluid from JEI into the slot.
- For a filled bucket, use the button beside the slot to switch between bucket and fluid. One bucket is 1000 mB.
- Click empty-handed to clear.

Set a channel to count only matching Storage Cards. Enable **Autocraft** to craft the shortfall.
For pumped fluids, wire the signal to the pump.

## Recipe

<Recipe id="advanced_nodes:advanced_storage_meter" />
