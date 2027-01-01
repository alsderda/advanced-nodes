package alsderda.advancednodes.client

import com.mojang.brigadier.arguments.IntegerArgumentType
import net.minecraft.commands.Commands
import net.minecraft.network.chat.Component
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent

/** `/starstyle`, to compare the looks of the stars in Micro Star Storages. Only for this client, and only until it is closed. */
object StarStyleCommand {
    var style = StarStyle.COMET_HOLE
        private set

    /** How many stars to show and how bright, whatever is really in the storages. */
    var preview: Pair<Int, Float>? = null
        private set

    fun register(event: RegisterClientCommandsEvent) {
        val root = Commands.literal("starstyle").executes { context ->
            pick(StarStyle.entries[(style.ordinal + 1) % StarStyle.entries.size]) { context.source.sendSystemMessage(it) }
        }
        for (style in StarStyle.entries) root.then(Commands.literal(style.name.lowercase()).executes { context -> pick(style) { context.source.sendSystemMessage(it) } })
        root.then(
            Commands.literal("preview")
                .then(Commands.literal("off").executes { preview = null; 1 })
                .then(Commands.argument("stars", IntegerArgumentType.integer(1, 6)).then(
                    Commands.argument("percent", IntegerArgumentType.integer(0, 100)).executes {
                        preview = IntegerArgumentType.getInteger(it, "stars") to IntegerArgumentType.getInteger(it, "percent") / 100f
                        1
                    },
                )),
        )
        event.dispatcher.register(root)
    }

    private fun pick(to: StarStyle, tell: (Component) -> Unit): Int {
        style = to
        tell(Component.literal("Star style ${to.ordinal + 1}/${StarStyle.entries.size}: ${to.name.lowercase()}"))
        return 1
    }
}
