package com.smartvehiclediagnostics.core

// Separate absence, unsupported data, and communication errors so callers cannot confuse them.
sealed interface DataState<out T> {
    data class Valid<T>(val value: T, val unit: String) : DataState<T>
    data object Unsupported : DataState<Nothing>
    data object NotDecoded : DataState<Nothing>
    data class CommFailure(val reason: String) : DataState<Nothing>
    data object Missing : DataState<Nothing>
}
