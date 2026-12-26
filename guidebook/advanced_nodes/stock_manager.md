---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:stock_manager
  title: Stock Manager
categories:
  - advanced_nodes_autocrafting
description: autocrafts items and fluids to keep a set amount in storage
item_ids:
- advanced_nodes:stock_manager
---

# Stock Manager

<BlockImage id="advanced_nodes:stock_manager" scale="4" p:facing="south" />

Autocrafts items and fluids to keep a set amount of each in
[Network Storage](../nodeworks-mechanics/network-storage.md). They are organized in groups, and each
group has its own amounts.

It needs a network with a <ItemLink id="network_controller" /> and a
[Crafting CPU](../items-blocks/crafting_cpu.md), and recipes for whatever you want to keep in stock.

## Setting up a group

1. Right-click the Stock Manager and click **+ Group**.
2. Give the group a name.
3. Set **Keep** to the amount you want to have of each item.
4. Set **Batch** to the amount to craft at a time.
5. Double-click items on the left to add them, or drag them into the group.

When you have less of an item than **Keep**, the Stock Manager crafts one batch after another until
there is enough. You can end up with a bit more than **Keep**, because it always crafts full batches. When a craft
didn't fit into storage, it waits until there is room before it crafts that item again.

For fluids, both numbers are in buckets.

The Stock Manager waits for an order even if its CPU is unloaded or disconnected. Reconnect
the CPU to resume the craft or cancel the order at the CPU so another one can take it.

A craft can start a second or two after the stock drops below **Keep**.

> **Note:** After you change **Keep**, **Batch** or the channel, it takes 5 seconds before anything
> is ordered.

## Channel

The Stock Manager counts every Storage Card on the network and puts what it crafts into any of them.
Pick a [channel](../lua-api/channel.md#choosing-a-channel) with the color button to the left of the
grid if it should only use the Storage Cards on that channel. The channel is for all groups, and the
grid shows what is stored on it.

Ingredients still come from the whole network.

## Finding items

The left side shows everything your network can craft that isn't in a group yet. An item can only
be in one group.

- To add many items at once, open a group, search on the left and click **Add matches**. This only
  adds what the search finds now, not items you get recipes for later.
- To search inside your groups too, turn on the **G** button next to the search.
- To craft an item just once, Alt-click it.

## Managing groups

- The box to the left of a group turns it on or off. Crafts that are already running still finish.
- **Max CPUs** limits how many Crafting CPUs the group can use at once. Each batch uses one.
- The buttons to the right of an open group sort its items, or only show items with a certain
  status, such as the ones with a problem.
- To go back to the list of groups, click **Back**, press Escape or use your mouse's back button.

> **Red text on a group?** Something is wrong with one of its items. Open the group to see which
> one, and hover over the item to see how to fix it.

## Recipe

<Recipe id="advanced_nodes:stock_manager" />
