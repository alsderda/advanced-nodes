# Advanced Nodes

An add-on for [Nodeworks](https://github.com/damienfamed75/nodeworks) that expands what is possible and makes your
life easier with quality of life improvements.

> **Still experimental: back up your world first.**

## New content

### Craft with fluids

Recipes can use and make fluids, straight from and into the tanks on your network. You can order a
fluid from a terminal just like an item.

### Run a machine from a single card

A **Crafting Card** runs recipes on the machine next to it, without a Processing Handler or a separate
network. The advanced version can use different sides of the machine and pick recipes by label.

### Move, stock and order with one card

An **Advanced Transfer Card** fills an inventory or tank, empties it, or keeps a set amount in it. If
something is missing, it can have it crafted.

### Keep things in stock

The **Stock Manager** crafts items and fluids whenever you run low. You sort them into groups, each
with its own amounts. The **Advanced Storage Meter** gives a redstone signal when an item or a fluid
runs low, and can order more.

### Store enormous amounts

The **Micro Star Storage** is a 4x4x4 cube that holds up to 256 kinds of items or 64 fluids, billions of each. With
the 64-bit limit it holds fewer kinds, but quintillions of each. It joins your network with just a Vacuum Pipe. It runs
on FE, and Nether Stars add slots.

### Fit bigger crafts in a Crafting CPU

**Iron, Gold, Diamond, Emerald and Netherite Crafting Buffers** each hold twice as many items as the one before, for
just one more heat. Modpacks can turn each of them off, or add a Copper one.

### Label your recipes

Give your recipes a label such as `smelting`, and an **Advanced Multi-Processing Handler** takes all of
them, including the ones you add later. You also choose how it shares the work between your machines.

### Find and edit your recipes in one place

The **Recipe Manager** lists every recipe stored on your network, machine recipes sorted by label. Click one to edit it
without looking for the storage it is in, or rename a label on all its recipes at once.

### Collect everything your machines make

An **Advanced Interface Handler** has an inventory of its own. Whatever your machines put into it goes to the craft
that waits for it, and everything else goes to storage, so byproducts don't clog your machines.

### Build straight from your network

The **Advanced Network Tool** places pipes, nodes and other network parts from your storage, and orders more before
you run out. You choose up to 9 of them. While you carry it, node screens also show your network's cards, ready to
click in. The **Advanced Building Tool** builds the same way with up to 9 blocks of your choice, from any mod.
Three enchantments give both tools more slots, more reach and fast mining.

### Link items from other mods

The **Advanced Broadcast Antenna** can act as an Applied Energistics 2 Wireless Access Point. Items from
other mods with AE2 compatibility, such as the gadgets from Building Gadgets or the Logistics Networks
wrench, can be linked to it and then use your Nodeworks network. This requires AE2 to be installed, but no
AE2 blocks or power.

## Quality of life improvements

- **Save recipes from JEI:** press **+** on a recipe in JEI and save it straight to your network with an
  **Advanced Terminal**. This works for crafting and machine recipes, and there is a wireless version too.
- **Order missing ingredients from JEI:** Ctrl+click **+** to fill the crafting grid and have your network
  craft what's missing.
- **Change cards in place:** in an **Advanced Node** you can change a card's settings without taking the
  card out. Crafting Cards and Advanced Transfer Cards go in this node.
- **Upgrade placed blocks:** right-click a Node, Inventory Terminal or any other block that has an Advanced
  version with an **Advanced Upgrade Kit**. The block keeps its contents, connections and settings.
- **Empty buckets into your network:** right-click the items in a terminal with a filled bucket.
- **Choose the CPU order:** a setting in the Network Controller decides whether crafts go to the smallest
  Crafting CPU they fit in, or to the largest first.
- **Fixes and better performance:** Advanced Nodes also improves Nodeworks itself, and this works with the
  normal Nodeworks blocks too. **[See the full list](https://github.com/alsderda/advanced-nodes/blob/main/docs/NODEWORKS-CHANGES.md)**

## Installing

You need:

- Minecraft **26.1.2** with NeoForge **26.1.2.109** or newer
- the official [Nodeworks](https://github.com/damienfamed75/nodeworks) **0.11.3** and the mods it requires

It has to be exactly that version of Nodeworks. When Nodeworks updates, wait for a new version of
Advanced Nodes before you update it. On a server, both the server and every player need the add-on.

JEI and Applied Energistics 2 are optional.

## Help and bugs

Every block and item is explained in the in-game Nodeworks guide, under **Advanced Nodes**.

Found a bug? [Report it here](https://github.com/alsderda/advanced-nodes/issues), even if it looks like
a Nodeworks bug. Advanced Nodes changes parts of Nodeworks, so it may come from this add-on.

Found a security problem? Please [report it privately](https://github.com/alsderda/advanced-nodes/blob/main/.github/SECURITY.md).

Licensed under [MIT](https://github.com/alsderda/advanced-nodes/blob/main/LICENSE).
