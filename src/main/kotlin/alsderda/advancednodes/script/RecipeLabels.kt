package alsderda.advancednodes.script

import alsderda.advancednodes.bridge.LabeledRule
import alsderda.advancednodes.handler.AdvancedHandlerTracker
import alsderda.advancednodes.handler.NetworkTags
import alsderda.advancednodes.tag.RecipeTags
import damien.nodeworks.network.NetworkSnapshot
import damien.nodeworks.script.RecipeHandlerRule
import damien.nodeworks.script.ScriptEngine
import damien.nodeworks.script.api.ApiSurface
import damien.nodeworks.script.api.LuaType
import damien.nodeworks.script.api.Job
import damien.nodeworks.script.api.RecipeMatcher
import damien.nodeworks.script.api.api
import damien.nodeworks.shadow.luaj.vm2.LuaError
import damien.nodeworks.shadow.luaj.vm2.LuaTable
import damien.nodeworks.shadow.luaj.vm2.LuaValue
import damien.nodeworks.shadow.luaj.vm2.Varargs
import damien.nodeworks.shadow.luaj.vm2.lib.VarArgFunction
import net.minecraft.server.level.ServerLevel
import java.util.function.Supplier

/**
 * Recipe labels (recipe tags in the code) in scripts: `network:recipes():label("smelting")` and
 * `job.label`. One per script, for the network its terminal is on.
 */
class RecipeLabels(private val level: ServerLevel, private val network: Supplier<NetworkSnapshot>) {

    /** What a handler asked for. */
    private class Wanted(val labels: Set<String>, val of: RecipeLabels)

    /** On every [ScriptEngine]. */
    interface Holder {
        fun getAdvancedNodesLabels(): RecipeLabels
    }

    private var byRecipe: Map<String, String> = emptyMap()
    private var readFrom: NetworkSnapshot? = null
    private var readVersion = -1
    private var readAt = 0L

    /** The label of the recipe with the id [recipe], empty for none. Looking the labels up goes through
     *  every Set, and this is asked many times for one craft. */
    fun of(recipe: String): String {
        val snapshot = network.get()
        val now = level.gameTime
        if (snapshot !== readFrom || readVersion != AdvancedHandlerTracker.version || now - readAt !in 0 until AdvancedHandlerTracker.REFRESH_INTERVAL) {
            byRecipe = NetworkTags.tagByName(level, snapshot)
            readFrom = snapshot
            readVersion = AdvancedHandlerTracker.version
            readAt = now
        }
        return byRecipe[recipe].orEmpty()
    }

    /** Gives [matcher] its `:label`. [rules] is where its `:handle` puts the handler. */
    fun addTo(matcher: LuaTable, rules: List<RecipeHandlerRule>) {
        val labels = LinkedHashSet<String>()
        matcher.set("label", function { args ->
            val names = strings(args)
            if (names.isEmpty()) labels.clear()
            for (name in names) {
                if (labels.size >= MAX_LABELS) throw LuaError("at most $MAX_LABELS recipe labels")
                labels += RecipeTags.normalize(name).ifEmpty { throw LuaError("'$name' can't be a recipe label, use letters, numbers, _ and -") }
            }
            matcher
        })
        val handle = matcher.get("handle")
        matcher.set("handle", function { args ->
            val handler = handle.invoke(args)
            if (labels.isNotEmpty()) (rules.last() as LabeledRule).setAdvancedNodesLabels(Wanted(labels.toSet(), this))
            handler
        })
    }

    companion object {
        private fun function(body: (Varargs) -> Varargs) = object : VarArgFunction() {
            override fun invoke(args: Varargs): Varargs = body(args)
        }

        private const val MAX_LABELS = 64

        /** What was passed to a method: strings and tables of them. Stops at the limit instead of
         *  reading on, Lua's own time limit doesn't reach in here. */
        private fun strings(args: Varargs): List<String> {
            val out = ArrayList<String>()
            fun add(value: LuaValue) {
                if (out.size >= MAX_LABELS) throw LuaError("at most $MAX_LABELS recipe labels")
                out += value.checkjstring()
            }
            for (i in 2..args.narg()) {
                val arg = args.arg(i)
                if (arg.istable()) for (k in 1..arg.length()) add(arg.get(k)) else if (!arg.isnil()) add(arg)
            }
            return out
        }

        @JvmStatic
        fun allows(wanted: Any?, recipe: String): Boolean = wanted !is Wanted || wanted.of.of(recipe) in wanted.labels

        @JvmStatic
        fun describe(rule: String, wanted: Any?): String = if (wanted is Wanted) "$rule label(${wanted.labels.joinToString(", ")})" else rule

        /** Puts the label into the [job] a script's handler gets. The labels are those of the handler's
         *  network, a recipe shared by antenna has none on the network that crafts. */
        @JvmStatic
        fun addTo(job: LuaTable, engine: ScriptEngine): LuaTable {
            val label = (engine as Holder).getAdvancedNodesLabels().of(job.get("name").tojstring())
            if (label.isNotEmpty()) job.set("label", LuaValue.valueOf(label))
            return job
        }

        private const val GUIDE = "nodeworks:lua-api/network.md#recipes"

        /** Tells the script editor about them. */
        @JvmStatic
        fun document(surface: ApiSurface): ApiSurface {
            val ours = when (surface.type.name) {
                RecipeMatcher.name -> api(RecipeMatcher) {
                    method("label") {
                        param("labels", LuaType.Primitive.String, description = "One or more recipe labels, or a table of them. Called with nothing, clears them.")
                        returns(RecipeMatcher)
                        description = "Only takes Processing Sets with one of these labels. They have to be in Advanced Processing Storage."
                        guidebookRef = GUIDE
                    }
                }
                Job.name -> api(Job) {
                    property("label", LuaType.Primitive.String.optional()) {
                        description = "The recipe label of the Processing Set, or nil if it has none."
                        guidebookRef = "nodeworks:lua-api/job.md#recipe"
                    }
                }
                else -> return surface
            }
            return surface.copy(methods = surface.methods + ours.methods, properties = surface.properties + ours.properties)
        }
    }
}
