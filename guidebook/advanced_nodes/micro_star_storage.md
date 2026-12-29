---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:micro_star_storage
  title: Micro Star Storage
categories:
  - advanced_nodes_devices
description: stores up to 256 kinds of items in enormous amounts
item_ids:
- advanced_nodes:micro_star_storage
---

# Micro Star Storage

<GameScene zoom="3" interactive={true}>
  <Block id="advanced_nodes:micro_star_storage" x="0" y="0" z="0" p:built="true" p:part="0" />
  <Block id="advanced_nodes:micro_star_storage" x="1" y="0" z="0" p:built="true" p:part="1" />
  <Block id="advanced_nodes:micro_star_storage" x="0" y="1" z="0" p:built="true" p:part="2" />
  <Block id="advanced_nodes:micro_star_storage" x="1" y="1" z="0" p:built="true" p:part="3" />
  <Block id="advanced_nodes:micro_star_storage" x="0" y="0" z="1" p:built="true" p:part="4" />
  <Block id="advanced_nodes:micro_star_storage" x="1" y="0" z="1" p:built="true" p:part="5" />
  <Block id="advanced_nodes:micro_star_storage" x="0" y="1" z="1" p:built="true" p:part="6" />
  <Block id="advanced_nodes:micro_star_storage" x="1" y="1" z="1" p:built="true" p:part="7" />
</GameScene>

Holds up to 256 kinds of items, and billions of each. It only takes items that stack, and it runs on FE.

## Setting it up

1. Place eight of the blocks in a 2x2x2 cube. They join by themselves.
2. Connect any side to your network with a <ItemLink id="pipe" />. It needs no Node and no Storage Card.
3. Connect any side to a source of FE.
4. Right-click it and put <ItemLink id="minecraft:nether_star" />s in the slot. Each one is used up and makes
   room for one more kind of item.

Items with different data, such as a different name, count as different kinds.

When all slots are in use, new kinds of items go to your other storage. A slot is free again once its last item is
taken out.

## FE

The cost depends on the item it has the most of. Other items don't add to it.

| Most of one item | FE per tick |
|---|---|
| 1 | 5 |
| 1,000 | about 100 |
| 1 million | about 1,900 |
| 2.1 billion (32-bit limit) | 50,000 |
| 1 trillion | about 340,000 |
| 9.2 quintillion (64-bit limit) | 50 million |

It has room for 1000 ticks' worth of FE, and that grows with the cost.

> **Out of FE?** Nothing is lost, but your network can't see or use what is inside. It starts again once it has
> enough FE for 5 seconds.

## Settings

- **Item limit:** how many of each item it keeps, 32-bit (2,147,483,647) or 64-bit (9,223,372,036,854,775,807).
  Anything above the limit is still taken in, and **destroyed**. Going back to 32-bit removes nothing that is
  already inside.
- **Priority**, **channel** and **filter** work as on a [Storage Card](../items-blocks/storage_card.md).

Scripts find it as `micro_star`.

## Breaking and moving it

Sneak while you mine to break it. Everything inside stays for as long as one of its eight blocks is left, and
is lost with the last one. So are the Nether Stars you put in.

To move it, break four blocks on one side and place them again on the opposite side. It can't be used until the
cube is whole again.

## Recipe

<Recipe id="advanced_nodes:micro_star_storage" />
