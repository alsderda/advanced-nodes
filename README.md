# Advanced Nodes

An add-on for [Nodeworks](https://modrinth.com/mod/nodeworks) that makes autocrafting easier to set
up, adds crafting with fluids, and fixes many bugs in Nodeworks itself.

> **Still experimental: back up your world first.**

## Features

### Save recipes from JEI

With an **Advanced Terminal** you can press **+** on a recipe in JEI and save it straight to your
network. This works for crafting recipes and for machine recipes. There is a wireless version too.

### Tag recipes instead of picking them one by one

Give your recipes a tag such as `smelting`, and an **Advanced Multi-Processing Handler** takes all of
them, including the ones you add later. You also choose how it shares the work between your machines.

### Run a machine from a single card

A **Crafting Card** runs recipes on the machine next to it, without a Processing Handler or a separate
network. The advanced version can use different sides of the machine and pick recipes by tag.

### Move, stock and order with one card

An **Advanced Transfer Card** fills an inventory or tank, empties it, or keeps a set amount in it. If
something is missing, it can have it crafted.

These cards go in an **Advanced Node**, where you can change a card's settings without taking it out.

### Craft with fluids

Recipes can use and make fluids, straight from and into the tanks on your network. You can order a
fluid from a terminal just like an item.

### Keep things in stock

The **Stock Manager** crafts items and fluids whenever you run low. You sort them into groups, each
with its own amounts. The **Advanced Storage Meter** gives a redstone signal when an item or a fluid
runs low, and can order more.

### Use your network with AE2 items

With Applied Energistics 2 installed, the **Advanced Broadcast Antenna** lets items that link to an AE2
network, such as the gadgets from Building Gadgets, use your Nodeworks network. You don't need any AE2
blocks or power. AE2's own wireless terminals can't be linked.

### Upgrade what you already have

Right-click a Node, Inventory Terminal or any other placed block that has an Advanced version with an
**Advanced Upgrade Kit** to upgrade it. It keeps its contents, connections and settings.

## Fixes for Nodeworks

Advanced Nodes also changes Nodeworks itself. It fixes crafts that got stuck, items that were lost or
doubled and settings that weren't saved, and it makes big networks lag less.

**[See everything it changes](docs/NODEWORKS-CHANGES.md)**

## Installing

You need:

- Minecraft **26.1.2** with NeoForge **26.1.2.109** or newer
- the official [Nodeworks](https://modrinth.com/mod/nodeworks) **0.11.3** and the mods it requires

It has to be exactly that version of Nodeworks. When Nodeworks updates, wait for a new version of
Advanced Nodes before you update it. On a server, both the server and every player need the add-on.

JEI and Applied Energistics 2 are optional.

## Help and bugs

Every block and item is explained in the in-game Nodeworks guide, under **Advanced Nodes**.

Found a bug? [Report it here](https://github.com/alsderda/advanced-nodes/issues), even if it looks like
a Nodeworks bug. Advanced Nodes changes parts of Nodeworks, so it may come from this add-on.

Licensed under [MIT](LICENSE).
