---
navigation:
  parent: advanced_nodes/index.md
  icon: advanced_nodes:advanced_interface_handler
  title: Advanced Interface Handler
categories:
  - advanced_nodes_autocrafting
description: collects outputs in an inventory of its own
item_ids:
- advanced_nodes:advanced_interface_handler
---

# Advanced Interface Handler

<BlockImage id="advanced_nodes:advanced_interface_handler" scale="4" p:facing="south" />

A handler with an inventory of its own. Everything a machine makes goes into it, and the handler passes it on to the craft
that waits for it. What no craft waits for, such as byproducts, goes to your main storage.

## Setup

The settings are on the buttons to the left of the window.

1. Put the handler between your network and the machines, as you would a [Processing Handler](../items-blocks/processing_handler.md).
2. Put a [Storage Card](../items-blocks/storage_card.md) on the **Insert** channel on every machine that gets ingredients.
3. Put a Transfer Card or an [Advanced Transfer Card](./advanced_transfer_card.md) set to **Extract** on every machine that
   makes something. It needs no output Storage Card.

Extract cards on this network always empty into the handler. If the side they face also gives out ingredients, add the outputs
as rules, or they pull the ingredients back out.

Hoppers, pipes and machines that eject can also put things straight into the handler.

## Several machines or steps

Give the input Storage Card and the Extract card of one production line the **same name**. What comes out of that line then goes to
the craft that runs on it. Without names, it goes to the craft that has waited longest for that item.

Several Interface Handlers on one machine network share everything. It doesn't matter which one an item ends up in.
Don't put other handlers on the same machine network, their crafts don't get anything from it.

## Parallel

- **Per Input Card**: a machine gets a new recipe once the last one is done and none of this network's ingredients are left in it.
- **On**: recipes go in whenever there is room.

Crafts wait as long as the machine needs, even if it runs out of power. Cancel the craft if its output will never come.

## Large orders

Set **Refill** to **When Half Empty** or **Continuously** if machines that work on several batches at once run partly idle
during large orders.

## When storage is full

Things wait in the handler, then in the machines. The screen shows how much is inside. Breaking the handler drops the items,
but **fluids are lost**.

## Recipe

<Recipe id="advanced_nodes:advanced_interface_handler" />
