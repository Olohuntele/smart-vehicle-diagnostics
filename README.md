# Smart Vehicle Diagnostic Hub (`mycar-doc`)

An ESP32-based vehicle diagnostics project with firmware for CAN communication, battery monitoring, an LCD, and power management, plus a host-side virtual vehicle simulator and native tests. The firmware and simulations have not been tested on a real vehicle.

---

## 🚀 Features

* **Firmware State Machine**: Implements `BOOT`, `LIVE_TELEMETRY`, `FAULT_ALERT`, and `SYSTEM_SLEEP` states.
* **OBD-II Fault Database (`lib/diagnostic_engine/obd_codes.h`)**: Contains 20 generic diagnostic trouble codes with severity tiers (`CRIT`, `WARN`, `ADVIS`), color indicators, and plain-English advice.
* **Battery Monitoring**: Samples the ESP32 ADC (`GPIO 34`) with moving-average filtering and reports configured voltage thresholds: Critical `<11.5V`, Low Battery `<12.0V`, and Alternator Failure `<13.0V` while running.
* **CAN Bus Requests and Response Handling**: Firmware configures the MCP2515 for 500kbps, sends one Mode 01 PID request per poll in round-robin order (RPM, coolant temperature, speed, throttle), and decodes received Mode 01 responses. It sends a Mode 03 DTC request every 15 seconds and processes received DTC responses.
* **I2C LCD**: Uses a 16x2 I2C LCD (`SDA:21`, `SCL:22`) to display battery/status information and decoded telemetry when available.
* **Deep Sleep**: Firmware enters ESP32 deep sleep based on ignition and engine/inactivity conditions, with EXT0 ignition-sense and periodic timer wake sources.
* **Host-Side Simulation and Tests**: The virtual ECU simulator models vehicle scenarios and generates simulated OBD responses. Native tests exercise diagnostic logic and simulation; these are not real-vehicle tests.

No testing has been performed on a real vehicle.

---

## 📂 Project Structure

```text
smart-vehicle-diagnostics/
├── .gitignore
├── .vscode/
│   └── extensions.json
├── platformio.ini
├── README.md
├── lib/
│   ├── diagnostic_engine/
│   │   ├── diagnostic_engine.cpp
│   │   ├── diagnostic_engine.h
│   │   └── obd_codes.h
│   └── virtual_ecu/
│       ├── virtual_ecu.cpp
│       └── virtual_ecu.h
├── src/
│   └── main.cpp
└── test/
    ├── interactive_sim/
    │   └── interactive_sim.cpp
    └── test_diagnostic/
        └── test_diagnostic.cpp
```

## Known limitations

- Mode 03 handles single-frame replies only; more than 2 DTCs are not fully read.
- Decoders do not yet distinguish unsupported, failed, or missing data.
- Tests use a simulator written with the same frame assumptions as the firmware, so they do not prove real-vehicle compatibility.
- The MCP2515 crystal frequency (8 MHz in code) and 5V/3.3V logic levels are unverified on the actual board.
- Nothing has been tested on a real vehicle.

---

## 🔌 Hardware Wiring Guide

| Component | ESP32 Pin | Description |
| :--- | :--- | :--- |
| **MCP2515 SPI (SCK)** | GPIO 18 | SPI Clock for CAN Bus |
| **MCP2515 SPI (MISO)** | GPIO 19 | SPI Master In Slave Out |
| **MCP2515 SPI (MOSI)** | GPIO 23 | SPI Master Out Slave In |
| **MCP2515 SPI (CS)** | GPIO 5 | Chip Select for MCP2515 |
| **Battery ADC** | GPIO 34 | Analog input for 12V battery voltage divider ($\sim$4.7:1 ratio) |
| **Ignition Sense** | GPIO 35 | Hardware ignition detection pin |
| **I2C LCD (SDA)** | GPIO 21 | I2C Data line for 16x2 LCD display |
| **I2C LCD (SCL)** | GPIO 22 | I2C Clock line for 16x2 LCD display |

---

## 🛠️ Build & Flash (PlatformIO)

1. Clone or open this repository in VS Code with the **PlatformIO IDE** extension.
2. Connect your ESP32 dev board via USB.
3. Build and upload the firmware:
   ```bash
   platformio run --target upload
   ```
4. Open the Serial Monitor (`115200` baud) to view real-time diagnostics and telemetry.
