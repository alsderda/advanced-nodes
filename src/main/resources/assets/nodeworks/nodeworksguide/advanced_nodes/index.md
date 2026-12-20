---
navigation:
  parent: index.md
  icon: advanced_nodes:advanced_multi_processing_handler
  title: Advanced Nodes
description: recipe tags, tag routing and CPU choice from the Advanced Nodes add-on
---

# Advanced Nodes

These pages come from the **Advanced Nodes** add-on. It adds:

- the [Advanced Processing Set](./advanced_processing_set.md), a <ItemLink id="processing_set" /> that can carry a recipe tag
- the [Advanced Processing Storage](./advanced_processing_storage.md), which reads those tags
- the [Advanced Multi-Processing Handler](./advanced_multi_processing_handler.md), which can take every Set with one tag, and has a **Distributed** toggle
- the [Advanced Upgrade Kit](./advanced_upgrade.md), which turns your existing blocks into the advanced ones in place

With the add-on installed, crafts also go to the **smallest idle Crafting CPU whose
buffer can hold them**, fastest first among equal sizes, so a big CPU stays free for
the crafts only it can run. Set `smallestCpuFirst = false` in
`serverconfig/advanced_nodes-server.toml` in the world folder to keep Nodeworks' own order (largest idle CPU first).
