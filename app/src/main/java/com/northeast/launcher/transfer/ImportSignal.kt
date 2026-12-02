package com.northeast.launcher.transfer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tells a running launcher UI that settings were imported over ADB, so it re-reads them. */
object ImportSignal {
    private val count = MutableStateFlow(0)
    val imports: StateFlow<Int> = count.asStateFlow()

    fun notifyImported() {
        count.value = count.value + 1
    }
}
