package alsderda.advancednodes

/**
 * Advanced Nodes builds on extension points only the alsderda Nodeworks fork has. Upstream
 * Nodeworks can share the fork's version number, so the mod version says nothing: the
 * check looks for the fork's API marker and its version instead, and stops the game with
 * a clear message rather than failing later on a missing method.
 */
object ForkCheck {
    /** The lowest `damien.nodeworks.api.NodeworksExtensionApi.VERSION` this build needs. */
    const val REQUIRED_API = 1

    /** Null when the installed Nodeworks will do, otherwise what is wrong. */
    fun problem(): String? {
        val api = try {
            Class.forName("damien.nodeworks.api.NodeworksExtensionApi")
        } catch (_: ClassNotFoundException) {
            return "Advanced Nodes needs the alsderda fork of Nodeworks (extension API $REQUIRED_API or later). " +
                "The installed Nodeworks has no extension API, it is probably the upstream build."
        }
        val version = try {
            api.getField("VERSION").getInt(null)
        } catch (_: ReflectiveOperationException) {
            val instance = api.getField("INSTANCE").get(null)
            api.getMethod("getVERSION").invoke(instance) as Int
        }
        if (version < REQUIRED_API) {
            return "Advanced Nodes needs Nodeworks extension API $REQUIRED_API or later, the installed fork has $version."
        }
        return null
    }
}
