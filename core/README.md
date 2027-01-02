# Kotlin/JVM diagnostic core

This is the host-side Kotlin/JVM core for vehicle diagnostic decoding. It has no Android dependencies and targets Java 17.

Implemented: Mode 01 PID decoding and supported-PID bitmaps, Mode 03 DTC parsing with explicit ambiguity handling, DTC validation, vehicle-link/session abstractions, and a labelled simulated ECU.

Not implemented: multi-frame OBD responses or validation against real-vehicle captures.

From this directory, run the tests with:

```shell
gradle test
```

## ELM327 link

The ELM327 protocol logic has been tested with a scripted fake connection, and the stream adapter has JVM tests using controlled fake streams. The Android Bluetooth Classic integration has only been build-verified; it has not been tested on a phone, real ELM327 hardware, or a real vehicle. Multi-line and multi-frame responses are rejected rather than reassembled or selected. With `ATH0`, ECU headers are hidden, so a response returned on one line cannot be independently attributed to an ECU.

## Run the demo

From `core/`, run the interactive console demo with:

```shell
gradle run --console=plain
```

It shows simulated ECU readings, diagnostic reports for available fault codes, and the guided troubleshooting flow when one is available. All data shown by the demo is simulated and is not from a real vehicle.
