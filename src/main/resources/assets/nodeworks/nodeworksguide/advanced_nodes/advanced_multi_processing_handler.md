---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_multi_processing_handler
  title: Advanced Multi-Processing Handler
categories:
  - autocrafting
  - requires_controller
description: a Multi-Processing Handler that can route by recipe tag
item_ids:
- advanced_nodes:advanced_multi_processing_handler
---

# Advanced Multi-Processing Handler

<BlockImage id="advanced_nodes:advanced_multi_processing_handler" scale="4" p:facing="south" />

Everything a <ItemLink id="multi_processing_handler" /> does, plus Tags mode and the
Distributed toggle.

## Tags mode

The button next to the search box switches the Handler between **Recipes**
and **Tags**. In Tags mode the list shows the
[recipe tags](./advanced_processing_set.md#recipe-tags) on the parent network instead of
the recipes, each with how many Processing Sets carry it. Click a tag and the
Handler takes every Set with that tag, including Sets you tag and add later,
with no trip back to the GUI.

Once a tag is picked, the search box shows the tag instead, and the list shows
every Set carrying it. Click the tag at the top to drop it and pick another.

- A Handler in Tags mode handles one tag.
- Only one Handler per network can own a tag. A tag another Handler owns is greyed out.
- A Set run through a tag can't be ticked on its own anywhere else, so no Set is
  picked twice.
- A Set ticked by name on another Handler, or claimed by a script, stays with that owner. It shows greyed in the tag's list.
- Each mode keeps its own choice, so switching back and forth loses nothing.
  Only the shown mode is active.

A Handler picks up a Set added to, removed from or retagged in an Advanced Processing Storage on the next tick, and checks everything else (bindings made elsewhere, chunks loading or unloading) every two seconds.

## Distributed

By default each craft is shared out over every machine behind the input cards, so 40 batches on eight furnaces cook five apiece. A batch is never split across two machines, and machines on higher-priority cards fill first.

Some machines run a large batch at once. Spreading one recipe over two of them gains nothing, and it is better if each runs a different recipe. Turn **Distributed** off and a craft fills one machine before the next gets any, choosing a machine no craft is running in first. With **Parallel** on as well, a second recipe then goes to a second machine instead of queuing behind the first.

<Recipe id="advanced_nodes:advanced_multi_processing_handler" />
