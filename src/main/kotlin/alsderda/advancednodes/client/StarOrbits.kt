package alsderda.advancednodes.client

import net.minecraft.client.Minecraft
import net.minecraft.util.Mth
import net.neoforged.neoforge.client.event.ClientTickEvent
import org.joml.Vector3f

/** Where the comets in a Micro Star Storage are. It follows from the time alone, so nothing has to be kept. */
object StarOrbits {
    /** By how much of it the distance from the center changes. */
    private const val SWING = 0.15
    private const val SPEED = 0.05
    private const val TILT_SPEED = 0.0091
    private const val TURN_SPEED = 0.0137
    /** The most the middle distance may be, so a comet stays inside. */
    const val MAX_RADIUS = 1.4

    /** Sets [to] to where comet [index] is at [time], in ticks, from the center, around [base] blocks away. [seed] tells
     *  storages apart. The orbit tilts and turns at speeds that share no multiple, so it never repeats. */
    fun at(index: Int, time: Double, seed: Double, base: Double, to: Vector3f): Vector3f {
        val own = seed + index * 2.39996
        val radius = (base * (1 + SWING * Mth.sin(time * 0.0273 + own * 3))).toFloat()
        // Closer ones are faster, and every other one goes the other way.
        val angle = own + time * SPEED / base * (if (index % 2 == 0) 1 else -1)
        val tilt = own * 1.7 + time * TILT_SPEED * (1 + index * 0.07)
        val turn = own * 2.3 - time * TURN_SPEED * (1 - index * 0.04)
        val x = radius * Mth.cos(angle)
        val flat = radius * Mth.sin(angle)
        val y = flat * Mth.sin(tilt)
        val z = flat * Mth.cos(tilt)
        val turnSin = Mth.sin(turn)
        val turnCos = Mth.cos(turn)
        return to.set(x * turnCos + z * turnSin, y, z * turnCos - x * turnSin)
    }
}

/** The time the comets go by. The server corrects the time of the world every second, which would throw them back. */
object StarClock {
    private var ticks = 0L
    private var last = 0.0

    fun onTick(event: ClientTickEvent.Post) {
        val game = Minecraft.getInstance()
        if (!game.isPaused && game.level?.tickRateManager()?.runsNormally() != false) ticks++
    }

    fun now(partialTick: Float): Double {
        last = maxOf(last, ticks + partialTick.toDouble())
        return last
    }
}
