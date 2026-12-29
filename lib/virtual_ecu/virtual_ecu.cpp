#include "virtual_ecu.h"

VirtualVehicleSimulator::VirtualVehicleSimulator() {
    setScenario(SCENARIO_NORMAL);
}

void VirtualVehicleSimulator::setScenario(VehicleScenario scenario) {
    currentScenario = scenario;
    activeDtcs.clear();

    switch (scenario) {
        case SCENARIO_NORMAL:
            ignitionOn = true;
            batteryVoltage = 14.2f;
            engineRpm = 850;
            vehicleSpeed = 0;
            coolantTemp = 90;
            throttlePos = 15;
            ecuConnected = true;
            lastRpmTime = 9500; // Fresh
            break;

        case SCENARIO_STOPPED:
            ignitionOn = true;
            batteryVoltage = 12.6f;
            engineRpm = 0;
            vehicleSpeed = 0;
            coolantTemp = 25;
            throttlePos = 0;
            ecuConnected = true;
            lastRpmTime = 9500;
            break;

        case SCENARIO_WEAK_BATT:
            ignitionOn = true;
            batteryVoltage = 11.2f; // < 11.5V Critical
            engineRpm = 0;
            vehicleSpeed = 0;
            coolantTemp = 20;
            throttlePos = 0;
            ecuConnected = true;
            lastRpmTime = 500;
            break;

        case SCENARIO_ALT_FAIL:
            ignitionOn = true;
            batteryVoltage = 12.4f; // Running but < 13.0V Alternator fault
            engineRpm = 850;
            vehicleSpeed = 0;
            coolantTemp = 88;
            throttlePos = 15;
            ecuConnected = true;
            lastRpmTime = 9500;
            break;

        case SCENARIO_ECU_LOSS:
            ignitionOn = true;
            batteryVoltage = 13.5f; // Charging
            engineRpm = 2000;
            vehicleSpeed = 60;
            coolantTemp = 92;
            throttlePos = 30;
            ecuConnected = false; // Lost
            lastRpmTime = 1000;   // Stale (>3000ms ago at currentTime 10000)
            break;

        case SCENARIO_ECU_RECOVERY:
            ignitionOn = true;
            batteryVoltage = 14.0f;
            engineRpm = 900;
            vehicleSpeed = 10;
            coolantTemp = 90;
            throttlePos = 20;
            ecuConnected = true; // Recovered
            lastRpmTime = 9800;  // Fresh
            break;

        case SCENARIO_DTCS:
            ignitionOn = true;
            batteryVoltage = 14.2f;
            engineRpm = 800;
            vehicleSpeed = 0;
            coolantTemp = 95;
            throttlePos = 15;
            ecuConnected = true;
            lastRpmTime = 9500;
            activeDtcs.push_back("P0300");
            activeDtcs.push_back("P0420");
            break;
    }
}

VehicleScenario VirtualVehicleSimulator::getCurrentScenario() const {
    return currentScenario;
}

bool VirtualVehicleSimulator::requestPID(uint8_t pid, uint8_t* outResponseDlc8) const {
    if (!ecuConnected) {
        return false; // No response from ECU
    }

    std::memset(outResponseDlc8, 0, 8);
    outResponseDlc8[0] = 0x03; // Number of additional bytes
    outResponseDlc8[1] = 0x41; // Mode 1 Positive Response
    outResponseDlc8[2] = pid;

    switch (pid) {
        case 0x0C: { // RPM = ((A*256)+B)/4 -> A*256+B = RPM * 4
            uint16_t val = (uint16_t)(engineRpm * 4);
            outResponseDlc8[0] = 0x04;
            outResponseDlc8[3] = (uint8_t)(val >> 8);
            outResponseDlc8[4] = (uint8_t)(val & 0xFF);
            break;
        }
        case 0x05: // Coolant = Temp + 40
            outResponseDlc8[3] = (uint8_t)(coolantTemp + 40);
            break;
        case 0x0D: // Speed = A
            outResponseDlc8[3] = (uint8_t)vehicleSpeed;
            break;
        case 0x11: // Throttle = (A * 100) / 255 -> A = (Throttle * 255) / 100
            outResponseDlc8[3] = (uint8_t)((throttlePos * 255) / 100);
            break;
        default:
            return false;
    }
    return true;
}

bool VirtualVehicleSimulator::requestMode03DTCs(uint8_t* outResponseDlc8) const {
    if (!ecuConnected || activeDtcs.empty()) {
        return false;
    }

    std::memset(outResponseDlc8, 0, 8);
    outResponseDlc8[0] = (uint8_t)(1 + (activeDtcs.size() * 2));
    outResponseDlc8[1] = 0x43; // Mode 3 Positive Response
    outResponseDlc8[2] = (uint8_t)activeDtcs.size();

    // Pack DTCs (simple simulation packing for P0300 -> 0x03, 0x00)
    size_t idx = 0;
    for (const auto& dtc : activeDtcs) {
        if (idx >= 2) break; // fits up to 2 DTCs in single frame
        uint8_t byteA = 0x00;
        uint8_t byteB = 0x00;
        if (dtc == "P0300") {
            byteA = 0x03; byteB = 0x00;
        } else if (dtc == "P0420") {
            byteA = 0x04; byteB = 0x20;
        } else {
            byteA = 0x01; byteB = 0x00;
        }
        outResponseDlc8[3 + (idx * 2)] = byteA;
        outResponseDlc8[3 + (idx * 2) + 1] = byteB;
        idx++;
    }
    return true;
}

EngineStatus VirtualVehicleSimulator::evaluateEngineStatus(unsigned long currentTime) const {
    return determineEngineStatus(batteryVoltage, ignitionOn, currentTime, lastRpmTime, engineRpm, ecuConnected);
}

std::string VirtualVehicleSimulator::evaluateWarnings(EngineStatus status) const {
    if (batteryVoltage < 11.5f) {
        return "CRITICAL VOLTAGE ALERT: Batt < 11.5V (Risk of no-start)";
    } else if (status == ENGINE_STOPPED && batteryVoltage < 12.0f) {
        return "Low Battery Warning: Battery below 12.0V";
    } else if ((status == ENGINE_RUNNING || status == ENGINE_UNKNOWN) && batteryVoltage < 13.0f) {
        return "Alternator Failure Warning: Charging voltage below 13.0V while operating";
    }
    return "System Normal / Healthy";
}
