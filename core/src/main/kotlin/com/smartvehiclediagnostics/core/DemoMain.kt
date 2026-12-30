package com.smartvehiclediagnostics.core

fun main() {
    DemoRunner(
        input = { readlnOrNull() },
        output = ::println
    ).run()
}
