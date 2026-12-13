package com.arcadelabs.synapse

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update

internal class ActiveOperations<T> {
    private val entries = MutableStateFlow<Map<String, T>>(emptyMap())

    fun snapshot(): Map<String, T> = entries.value
    fun put(id: String, operation: T) = entries.update { it + (id to operation) }
    fun remove(id: String) = entries.update { it - id }
}
