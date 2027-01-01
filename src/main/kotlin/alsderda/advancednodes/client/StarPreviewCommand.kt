package alsderda.advancednodes.client

import com.mojang.brigadier.arguments.IntegerArgumentType
import net.minecraft.commands.Commands
import net.neoforged.neoforge.client.event.RegisterClientCommandsEvent

/** `/starpreview`, to see a Micro Star Storage as full as you like. Only for this client, and only until it is closed. */
object StarPreviewCommand {
    /** How many comets to show and how bright, whatever is really in the storages. */
    var preview: Pair<Int, Float>? = null
        private set

    fun register(event: RegisterClientCommandsEvent) {
        event.dispatcher.register(
            Commands.literal("starpreview")
                .then(Commands.literal("off").executes { preview = null; 1 })
                .then(Commands.argument("comets", IntegerArgumentType.integer(1, 12)).then(
                    Commands.argument("percent", IntegerArgumentType.integer(0, 100)).executes {
                        preview = IntegerArgumentType.getInteger(it, "comets") to IntegerArgumentType.getInteger(it, "percent") / 100f
                        1
                    },
                )),
        )
    }
}
