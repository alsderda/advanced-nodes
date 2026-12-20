package alsderda.advancednodes

import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** The Nodeworks jar this build compiles against has every member the Mixins target. */
class ForkCheckTest {

    @Test
    fun theBuiltForkPasses() {
        assertNull(ForkCheck.problem())
    }

    @Test
    fun aNodeworksWithoutTheForkCodeIsNamed() {
        val empty = object : ClassLoader(null) {}
        val problem = ForkCheck.problem(empty)
        assertNotNull(problem)
        assertTrue(problem!!.contains("MachineBank")) { problem }
    }
}
