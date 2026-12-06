package com.bongiemahn.screenrec

import kotlinx.coroutines.flow.MutableStateFlow

/** Tiny in-process bridge between the recording service and the UI. */
object RecState {
    val recording = MutableStateFlow(false)
    val startedAt = MutableStateFlow(0L)
    val savedTick = MutableStateFlow(0)
    val error = MutableStateFlow<String?>(null)
}
