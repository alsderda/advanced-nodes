---
navigation:
  parent: index.md
  icon: advanced_nodes:advanced_multi_processing_handler
  title: Advanced Nodes
description: recipe tags, tag routing and CPU choice from the Advanced Nodes add-on
---

# Advanced Nodes

Want one furnace bank to handle every smelting recipe?

1. Give each [Advanced Processing Set](./advanced_processing_set.md) the tag `smelting`.
2. Put the Sets in [Advanced Processing Storage](./advanced_processing_storage.md).
3. Open the [Advanced Multi-Processing Handler](./advanced_multi_processing_handler.md), switch to **Tags** and select `smelting`.

An [Advanced Terminal](./advanced_terminal.md) writes the Sets and puts them in storage for you.
New Sets with that tag join automatically. Use an [Advanced Upgrade Kit](./advanced_upgrade.md)
to keep your existing blocks and settings.

The [Stock Manager](./stock_manager.md) keeps items your network can craft in stock.
The [Advanced Broadcast Antenna](./advanced_broadcast_antenna.md) links Building Gadgets and
other items with AE2 support to your network.

Advanced Nodes also picks the smallest idle CPU that fits each craft by default,
leaving larger CPUs free for big orders.
