package alsderda.advancednodes.star

import alsderda.advancednodes.AdvancedNodes
import alsderda.advancednodes.text
import com.mojang.brigadier.arguments.StringArgumentType
import net.minecraft.ChatFormatting
import net.minecraft.commands.CommandSourceStack
import net.minecraft.commands.Commands
import net.minecraft.commands.SharedSuggestionProvider
import net.minecraft.network.chat.ClickEvent
import net.minecraft.network.chat.Component
import net.minecraft.network.chat.HoverEvent
import net.minecraft.server.level.ServerLevel
import net.neoforged.neoforge.event.RegisterCommandsEvent
import net.neoforged.neoforge.transfer.fluid.FluidResource
import net.neoforged.neoforge.transfer.item.ItemResource
import java.util.Locale

/** Finds storages that no block in the world belongs to, and deletes the ones an admin names. */
object StarCommand {
    private const val NAME = "micro_star"

    fun register(event: RegisterCommandsEvent) {
        event.dispatcher.register(
            Commands.literal(AdvancedNodes.MOD_ID).then(
                Commands.literal(NAME).requires(Commands.hasPermission(Commands.LEVEL_ADMINS))
                    .then(Commands.literal("check").executes { check(it.source) })
                    .then(Commands.literal("delete").then(
                        Commands.argument("id", StringArgumentType.word())
                            .suggests { context, builder ->
                                SharedSuggestionProvider.suggest(context.source.server.allLevels.flatMap { MicroStars.of(it).knownAbandoned }.map { it.id.toString() }, builder)
                            }
                            .executes { delete(it.source, StringArgumentType.getString(it, "id").lowercase(Locale.ROOT)) },
                    )),
            ),
        )
    }

    private fun check(source: CommandSourceStack): Int {
        val levels = source.server.allLevels.toList()
        val total = levels.sumOf { MicroStars.of(it).all.size }
        val abandoned = levels.flatMap { level -> MicroStars.of(level).abandoned(level).map { level to it } }
        if (abandoned.isEmpty()) {
            source.sendSuccess({ text("star.command.none", total) }, false)
            return 0
        }
        source.sendSuccess({ text("star.command.found", total, abandoned.size) }, false)
        for ((level, star) in abandoned) source.sendSuccess({ text("star.command.entry", id(star), place(star), dimension(level), age(star), contents(star)) }, false)
        source.sendSuccess({ text("star.command.warning").withStyle(ChatFormatting.YELLOW) }, false)
        source.sendSuccess({ text("star.command.delete", deleting("<id>")) }, false)
        return abandoned.size
    }

    /** The start of an id is enough while no other has the same. */
    private fun delete(source: CommandSourceStack, id: String): Int {
        val found = source.server.allLevels.flatMap { level -> MicroStars.of(level).all.filter { it.id.toString().startsWith(id) }.map { level to it } }
        // After a crash during a move between dimensions, one that has blocks and one without can have the same id.
        for (level in found.map { it.first }.distinct()) MicroStars.of(level).abandoned(level)
        val abandoned = found.filter { (_, star) -> star.blocks.isEmpty() }
        val problem = when {
            found.isEmpty() -> text("star.command.unknown", id)
            abandoned.size > 1 || found.distinctBy { it.second.id }.size > 1 -> text("star.command.several", id)
            abandoned.isEmpty() -> found.first().let { (level, star) -> text("star.command.in_use", id(star), star.blocks.size, place(star), dimension(level)) }
            else -> null
        }
        if (problem != null) {
            source.sendFailure(problem)
            return 0
        }
        val (level, star) = abandoned.single()
        MicroStars.of(level).delete(star)
        source.sendSuccess({ text("star.command.deleted", star.id.toString(), contents(star)) }, true)
        return 1
    }

    private fun deleting(id: String) = "${AdvancedNodes.MOD_ID} $NAME delete $id"

    private fun id(star: MicroStar): Component = Component.literal(star.id.toString()).withStyle {
        it.withColor(ChatFormatting.AQUA)
            .withClickEvent(ClickEvent.SuggestCommand("/" + deleting(star.id.toString())))
            .withHoverEvent(HoverEvent.ShowText(text("star.command.click")))
    }

    private fun place(star: MicroStar) = star.lastCorner?.toShortString() ?: "?"

    private fun dimension(level: ServerLevel) = level.dimension().identifier().toString()

    private fun age(star: MicroStar): Component {
        val minutes = (System.currentTimeMillis() - (star.goneSince ?: System.currentTimeMillis())).coerceAtLeast(0L) / 60_000
        return when {
            minutes < 120 -> text("star.command.minutes", minutes)
            minutes < 48 * 60 -> text("star.command.hours", minutes / 60)
            else -> text("star.command.days", minutes / (24 * 60))
        }
    }

    private fun contents(star: MicroStar): Component {
        val most = star.contents.largest
        val name = when (val resource = most?.resource) {
            is ItemResource -> resource.toStack(1).hoverName
            is FluidResource -> resource.toStack(1).hoverName
            else -> return text("star.command.holds", star.contents.used, star.stars)
        }
        return text("star.command.holds.most", star.contents.used, star.stars, name, String.format(Locale.ROOT, "%,d", most.count))
    }
}
