---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:micro_star_storage
  title: Micro Star Storage
categories:
  - advanced_nodes_devices
description: stores items or fluids in enormous amounts
item_ids:
- advanced_nodes:micro_star_storage
---

# Micro Star Storage

<GameScene zoom="2" interactive={true}>
  <ImportStructure src="assets/assemblies/micro_star_storage.snbt" />
</GameScene>

Holds up to 256 kinds of items or 64 fluids, and billions of each. It runs on FE. It only takes items that stack.

## Setting it up

1. Place 64 of the blocks in a solid 4x4x4 cube. They join by themselves.
2. Connect one of its edges to your network with a <ItemLink id="pipe" />. It needs no Node and no Storage Card.
3. Connect another block on its edges to a source of FE.
4. Right-click it, click **+ Add rule** and choose what goes in. A new storage starts with an empty whitelist, which
   takes **nothing**. To take everything, switch it to **Blacklist**.

> **Nothing connects?** Pipes and cables only join the outer ring of blocks on each side, corners included. The four
> blocks in the middle of a side take no connection. Where something is connected, you see a socket.

## Slots

It starts with 4 slots. Put <ItemLink id="minecraft:nether_star" />s in the slot on its screen to add more, up to 256.
Each star is used up and adds one.

How many slots something takes depends on the **limit** you set:

| | 32-bit | 64-bit |
|---|---|---|
| Each kind of item | 1 | 16 |
| Each fluid | 4 | 64 |

Items with different data, such as a different name, count as different kinds.

When there are no slots left for them, new kinds of items go to your other storage. The slots are free again once the
last item of a kind is taken out.

## Fluids

Switch **Stores** to **Fluids** to keep fluids instead of items. This only works while the storage is empty.

A fluid takes four times the slots of an item, so there is room for one without any Nether Stars, and for up to 64
with all of them. Amounts are in mB, a bucket is 1000.

Rules for fluids look like `$fluid:minecraft:water`. Drag the fluid in from JEI, or click the list with a full
bucket. When the storage is empty again, you can switch it back.

## FE

The cost depends on the item or fluid it has the most of. The others don't add to it.

| Most of one item, or mB of one fluid | FE per tick |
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

- **Limit:** how much it keeps of each item, or mB of each fluid: 32-bit (2,147,483,647) or 64-bit
  (9,223,372,036,854,775,807). Anything above the limit is still taken in, and **destroyed**. 64-bit needs 16 times the
  slots, so you can only switch to it when there are enough for what is inside. You can't go back to 32-bit while it
  holds more than that of anything.
- **Priority**, **channel** and **filter** work as on a [Storage Card](../items-blocks/storage_card.md), except that a
  whitelist without rules takes nothing. The filter only decides what goes in, not what can be taken out.

Scripts find it as `micro_star`.

## Pulling from other storage

Set **Pull** to have it collect things from the other storages on your network by itself:

- **Whitelist:** everything a rule of its whitelist matches.
- **Contents:** more of what is already inside, even if the whitelist doesn't name it. Items on a blacklist stay out.
- **Both:** the two together.

It keeps pulling at the limit and **destroys** what is above it. That way your other storage never fills up with
things you have more than enough of.

It leaves storages with a higher priority alone, so raise the priority of a chest that should keep its items.
Two that pull at the same priority don't take from each other. After a change, pulling starts a few seconds later.

## Breaking and moving it

Sneak while you mine to break it. Everything inside stays for as long as one of its 64 blocks is left, and
is lost with the last one. So are the Nether Stars you put in.

To move it, break the 16 blocks on one side and place them again on the opposite side. It can't be used until the
cube is whole again.

A 2x2x2 cube from an older version still has everything inside. Build it up to 4x4x4 to use it again.

## Recipe

<Recipe id="advanced_nodes:micro_star_storage" />
