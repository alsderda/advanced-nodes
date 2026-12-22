package alsderda.advancednodes

import net.minecraft.network.chat.Component
import net.minecraft.network.chat.MutableComponent

/** A text from `assets/advanced_nodes/lang`, in the language of whoever reads it. */
fun text(key: String, vararg args: Any): MutableComponent = Component.translatable("gui.advanced_nodes.$key", *args)

/** [text] in the language of this side. On the server only for what Nodeworks sends as a plain string. */
fun tr(key: String, vararg args: Any): String = text(key, *args).string

/** A tooltip, one text with line breaks. The first line is its heading. */
fun trLines(key: String, vararg args: Any): List<String> = tr(key, *args).split('\n')
