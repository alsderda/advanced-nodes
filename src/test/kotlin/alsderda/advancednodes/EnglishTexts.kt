package alsderda.advancednodes

import com.google.gson.JsonParser
import net.minecraft.locale.Language
import net.minecraft.network.chat.FormattedText
import net.minecraft.util.FormattedCharSequence
import java.io.File

/** The add-on's language file, which only the mod loader would add to Minecraft's. */
object EnglishTexts {
    val ALL: Map<String, String> = JsonParser.parseString(File("src/main/resources/assets/advanced_nodes/lang/en_us.json").readText())
        .asJsonObject.entrySet().associate { it.key to it.value.asString }

    private val vanilla = Language.getInstance()

    fun use() = Language.inject(object : Language() {
        override fun getOrDefault(key: String, fallback: String) = ALL[key] ?: vanilla.getOrDefault(key, fallback)
        override fun has(key: String) = key in ALL || vanilla.has(key)
        override fun isDefaultRightToLeft() = false
        override fun getVisualOrder(text: FormattedText): FormattedCharSequence = vanilla.getVisualOrder(text)
    })
}
