---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_processing_storage
  title: Advanced Processing Storage
description: Processing Storage that reads recipe tags
item_ids:
- advanced_nodes:advanced_processing_storage
---

# Advanced Processing Storage

<BlockImage id="advanced_nodes:advanced_processing_storage" scale="4" p:facing="south" />

Works exactly like a <ItemLink id="processing_storage" />: it holds Processing Sets,
joins storage clusters, and can be broadcast to other networks. It also reads the
tags on [Advanced Processing Sets](./advanced_processing_set.md) inside it, so
[Advanced Multi-Processing Handlers](./advanced_multi_processing_handler.md) can route by tag.

It takes ordinary Processing Sets too, and you can mix ordinary and advanced storage
in one cluster. Only the advanced ones are read for tags.

Tags on Sets that reach a network through a Receiver Antenna are not used there. The
providing network's own Advanced Handlers handle them.

<Recipe id="advanced_nodes:advanced_processing_storage" />

To keep a Processing Storage that is already set up, use an
[Advanced Upgrade Kit](./advanced_upgrade.md) on it instead of rebuilding it.
