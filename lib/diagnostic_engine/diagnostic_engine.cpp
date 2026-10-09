#include "diagnostic_engine.h"

EngineStatus determineEngineStatus(float voltage, bool ignitionOn, unsigned long currentTime, unsigned long lastRpmTime, int rpm, bool ecuConn, unsigned long staleTimeout) {
    if (!ignitionOn) {
        return ENGINE_STOPPED;
    }

    bool hasFreshRpm = (currentTime - lastRpmTime < staleTimeout);
    if (hasFreshRpm) {
        return (rpm > 300) ? ENGINE_RUNNING : ENGINE_STOPPED;
    }

    // RPM is stale or ECU disconnected -> use charging voltage as supporting evidence
    if (voltage >= 13.1f) {
        return ENGINE_UNKNOWN; // Engine likely running, but RPM telemetry unconfirmed
    } else {
        return ENGINE_STOPPED;
    }
}

void decodeOBDResponse(uint8_t pid, const uint8_t* data, uint8_t dlc, int &rpm, int &coolantTemp, int &speed, int &throttle) {
    switch (pid) {
        case 0x0C: // Engine RPM: ((A*256)+B)/4
            if (dlc >= 5) {
                rpm = ((data[3] * 256) + data[4]) / 4;
            }
            break;
        case 0x05: // Coolant Temperature: A - 40
            if (dlc >= 4) {
                coolantTemp = (int)data[3] - 40;
            }
            break;
        case 0x0D: // Vehicle Speed: A
            if (dlc >= 4) {
                speed = data[3];
            }
            break;
        case 0x11: // Throttle Position: (A * 100) / 255
            if (dlc >= 4) {
                throttle = (data[3] * 100) / 255;
            }
            break;
        default:
            break;
    }
}

bool decodeDTCBytes(uint8_t byteA, uint8_t byteB, char* outDtcStr) {
    if (byteA == 0x00 && byteB == 0x00) {
        return false; // Empty / Padding
    }

    char prefix = 'P';
    uint8_t typeBits = (byteA >> 6) & 0x03;
    switch (typeBits) {
        case 0: prefix = 'P'; break; // Powertrain
        case 1: prefix = 'C'; break; // Chassis
        case 2: prefix = 'B'; break; // Body
        case 3: prefix = 'U'; break; // Network
    }

    snprintf(outDtcStr, 6, "%c%X%X%X%X",
             prefix,
             (byteA >> 4) & 0x03,
             byteA & 0x0F,
             (byteB >> 4) & 0x0F,
             byteB & 0x0F);
    return true;
}
