package alsderda.advancednodes.compat.ae2

import damien.nodeworks.compat.ae2.Ae2ItemStorageHandle
import damien.nodeworks.platform.ItemStorageHandle

/** Only loaded with AE2. */
internal object MeStorages {
    /** The ME storage behind [storage]. All ME Interfaces without a stock of their own show their
     *  network's, those with one show just that. */
    fun of(storage: ItemStorageHandle): Any? = (storage as? Ae2ItemStorageHandle)?.me
}
