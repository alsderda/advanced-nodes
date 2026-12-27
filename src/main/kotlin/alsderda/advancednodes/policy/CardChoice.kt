package alsderda.advancednodes.policy

/**
 * Parallel per input card: which input cards one recipe may take, best first. Free of
 * game classes so it can be tested, [PerCardDispatch] supplies the cards and tries the
 * choices.
 *
 * A choice names one card per input, the same card for every input it can take them all
 * through. It never touches a card another recipe is on, and keeps each batch together
 * when Work in Batches is on and a machine has a card for every input.
 */
object CardChoice {
    /** Choices tried on one machine, or over loose cards, when no single card takes every input. */
    const val MAX_MIXED = 256

    /** Cards per input considered when the inputs go to different blocks. */
    const val MAX_LOOSE = 4

    /**
     * @param inputs the cards that take each distinct input, in card priority order
     * @param block the machine a card faces
     * @param free no other recipe is on the card
     * @param live the card faces a block that holds items, asked only of free cards
     * @param fits the card has room for one batch of the input at that index on its own,
     *  asked only for inputs that go to different blocks
     */
    fun <C : Any> choices(
        inputs: List<List<C>>,
        block: (C) -> Any,
        priority: (C) -> Int,
        free: (C) -> Boolean,
        live: (C) -> Boolean,
        fits: (Int, C) -> Boolean,
        inBatches: Boolean = true,
    ): Sequence<List<C>> = sequence {
        if (inputs.isEmpty() || inputs.any { it.isEmpty() }) return@sequence
        val byBlock = inputs.map { it.groupBy(block) }
        // Highest card priority first, then machines no recipe is on, then card order.
        val machines = byBlock.flatMapTo(LinkedHashSet<Any>()) { it.keys }
            .filter { m -> byBlock.all { m in it } }
            .sortedWith(
                compareByDescending<Any> { m -> byBlock.maxOf { it.getValue(m).maxOf(priority) } }
                    .thenBy { m -> byBlock.any { cards -> cards.getValue(m).any { !free(it) } } }
            )
        var anyMachine = false
        for (m in machines) {
            val cards = byBlock.map { it.getValue(m) }
            // A card with a recipe on it faces a real machine.
            if (!anyMachine) anyMachine = cards.any { side -> side.any { !free(it) || live(it) } }
            yieldAll(combinations(cards.map { side -> side.filter { free(it) && live(it) } }))
        }
        if (anyMachine && (inBatches || inputs.size == 1)) return@sequence
        // Separate destinations are allowed without batching or when no block takes every input.
        yieldAll(combinations(inputs.mapIndexed { i, cards ->
            cards.asSequence().filter { free(it) && live(it) && fits(i, it) }.take(MAX_LOOSE).toList()
        }))
    }

    /** One card for every input first, then mixes, at most [MAX_MIXED] of them. */
    private fun <C : Any> combinations(open: List<List<C>>): Sequence<List<C>> = sequence {
        if (open.any { it.isEmpty() }) return@sequence
        for (card in open[0]) {
            if (open.all { cards -> cards.any { it === card } }) yield(List(open.size) { card })
        }
        if (open.size == 1) return@sequence
        val index = IntArray(open.size)
        repeat(MAX_MIXED) {
            val mix = List(open.size) { open[it][index[it]] }
            if (mix.any { it !== mix[0] }) yield(mix)
            var i = open.size - 1
            while (i >= 0 && ++index[i] == open[i].size) index[i--] = 0
            if (i < 0) return@sequence
        }
    }
}
