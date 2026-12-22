# Moving from a fork build that had tags built in

Fork builds before `934d5bf` had recipe tags, Tags mode and Distributed built in. The
current fork keeps their saved data but no longer uses it:

- A Multi-Processing Handler saved in **Tags mode** sits **idle**. Its GUI counter says so,
  and the Diagnostic Tool shows the old tag. Its ticked recipes are kept.
- A Handler saved with **Distributed off** spreads batches as usual.
- Processing Sets keep their old `recipeTag` data, and work as untagged sets.

**Back up the world before installing both jars.** Test on a copy. Once converted,
blocks and items use Advanced Nodes IDs. Restore the backup to return to the old build.

1. **Storage converts automatically.** When a chunk loads, Processing Storage containing
   an ordinary Processing Set with a legacy recipe tag becomes Advanced Processing Storage.
   Only those tagged sets become Advanced Processing Sets. Their slots, stack counts,
   recipes and tags stay intact. Other storage in the same cluster stays ordinary.
   The server processes up to 32 queued blocks per tick and logs each upgrade.
2. **Loose sets** in your inventory and Ender Chest convert on login. Other inventories
   are not scanned. For a tagged set in a chest, move it into your inventory and log
   back in. Crafting new Advanced Sets (eight Processing Sets around an
   Advanced Upgrade Kit) gives blank sets, so it does not carry a recipe over.
3. **Handlers stay as they are.** Craft an Advanced Multi-Processing Handler and select
   the existing tag, or use an Advanced Upgrade Kit on the old handler to retain its
   links, channels, recipe selections, Parallel, Tags and Distributed settings.
