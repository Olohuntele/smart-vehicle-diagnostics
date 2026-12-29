package com.smartvehiclediagnostics.core

data class Reading<T>(val state: DataState<T>, val source: DataSource)
