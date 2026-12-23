---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:stock_manager
  title: Stock Manager
categories:
  - advanced_nodes_autocrafting
description: keep crafted items and fluids in stock, in groups
item_ids:
- advanced_nodes:stock_manager
---

# Stock Manager

<BlockImage id="advanced_nodes:stock_manager" scale="4" p:facing="south" />

Keeps items and fluids your network can craft in stock. Connect it to a network with a Network Controller
and a Crafting CPU, then right-click it.

1. Click **+ Group**. Name the group and set **Keep**, how many of each item to have in storage,
   and **Batch**, how many to craft at a time.
2. Double-click items on the left of the screen, or drag them into the group. In the list of groups, drag them onto
   a group.

To add many items at once, open a group and search on the left. The **Add matches** button below the
group's items puts everything the search finds right now into the group. Items that match later
are not added by themselves.

When storage holds fewer of an item than **Keep**, one batch is crafted, then the next until
there are enough. The last batch can go over the number. For a fluid both numbers are in buckets. After you change **Keep** or **Batch**,
the group waits 5 seconds before it orders anything new.

The left of the screen is an Inventory Terminal that only shows what the network can craft and
no group has yet. The buttons at its left change the size and the sorting, as in any terminal,
and Alt-click crafts an item once. The **G** button next to the search makes it search the
groups too.

- The groups are listed by name.
- The box at the left of a group turns it on and off. Crafts that already run are finished.
- **Max CPUs** is how many Crafting CPUs it may use at once. Each batch takes one.
- A group with a problem says so in red. Open it to see what's wrong with which item, and point at
  the item for what to do about it.
- The buttons at the right of an open group sort its items by name or by status, and show only
  the items with a problem, waiting for a CPU, being crafted or in stock.
- **Back**, Escape or the back button of the mouse over an open group leads back to the list.
- An item can be in one group.

<Recipe id="advanced_nodes:stock_manager" />
