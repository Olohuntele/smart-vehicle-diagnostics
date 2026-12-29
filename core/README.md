# Kotlin/JVM diagnostic core

This is the host-side Kotlin/JVM core for vehicle diagnostic decoding. It has no Android dependencies and targets Java 17.

Implemented: Mode 01 PID decoding and supported-PID bitmaps, Mode 03 DTC parsing with explicit ambiguity handling, DTC validation, vehicle-link/session abstractions, and a labelled simulated ECU.

Not implemented: multi-frame OBD responses, validation against real-vehicle captures, or Android integration.

From this directory, run the tests with:

```shell
gradle test
```
