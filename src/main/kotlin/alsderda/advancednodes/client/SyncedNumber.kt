package alsderda.advancednodes.client

/** A number the player can change on a screen while the server has the last word on it. */
class SyncedNumber {
    /** What to show, null until the server sent it. */
    var value: Int? = null
        private set
    private var wait = 0

    /** The player made it [number]. True when that is a change to send. */
    fun edit(number: Int): Boolean {
        if (number == value) return false
        value = number
        wait = ECHO_TICKS
        return true
    }

    /** Every tick, with what the server sent last. Right after an edit that is still an older number. */
    fun tick(server: Int) {
        if (wait > 0) wait-- else value = server
    }

    companion object {
        const val ECHO_TICKS = 40
    }
}
