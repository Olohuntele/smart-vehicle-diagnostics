#ifndef DIAGNOSTIC_ENGINE_H
#define DIAGNOSTIC_ENGINE_H

#include <cstdint>
#include <cstring>
#include <cstdio>
#include "obd_codes.h"

enum EngineStatus {
    ENGINE_STOPPED,
    ENGINE_RUNNING,
    ENGINE_UNKNOWN
};

// Pure diagnostic and engine evaluation functions (hardware-independent for testing)
EngineStatus determineEngineStatus(float voltage, bool ignitionOn, unsigned long currentTime, unsigned long lastRpmTime, int rpm, bool ecuConn, unsigned long staleTimeout = 3000);

void decodeOBDResponse(uint8_t pid, const uint8_t* data, uint8_t dlc, int &rpm, int &coolantTemp, int &speed, int &throttle);

bool decodeDTCBytes(uint8_t byteA, uint8_t byteB, char* outDtcStr);

#endif
