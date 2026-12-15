package de.jamdevlab.noduslux.data

import android.content.Context
import de.jamdevlab.noduslux.core.Oui

/** Loads assets/oui.txt once, on first use. Call from a background thread. */
object OuiAsset {
    @Volatile private var oui: Oui? = null

    fun get(context: Context): Oui = oui ?: synchronized(this) {
        oui ?: context.applicationContext.assets.open("oui.txt").bufferedReader().use { Oui.parse(it.lineSequence()) }.also { oui = it }
    }
}
