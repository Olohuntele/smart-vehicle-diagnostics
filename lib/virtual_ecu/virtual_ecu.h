#ifndef VIRTUAL_ECU_H
#define VIRTUAL_ECU_H

#include <cstdint>
#include <cstring>
#include <vector>
#include <string>
#include "diagnostic_engine.h"

enum VehicleScenario {
    SCENARIO_NORMAL = 1,
    SCENARIO_STOPPED,
    SCENARIO_WEAK_BATT,
    SCENARIO_ALT_FAIL,
    SCENARIO_ECU_LOSS,
    SCENARIO_ECU_RECOVERY,
    SCENARIO_DTCS
};

class VirtualVehicleSimulator {
private:
    VehicleScenario currentScenario;
    bool ignitionOn;
    float batteryVoltage;
    int engineRpm;
    int vehicleSpeed;
    int coolantTemp;
    int throttlePos;
    bool ecuConnected;
    unsigned long lastRpmTime;
    std::vector<std::string> activeDtcs;

public:
    VirtualVehicleSimulator();

    void setScenario(VehicleScenario scenario);
    VehicleScenario getCurrentScenario() const;

    // Simulation parameter getters
    bool isIgnitionOn() const { return ignitionOn; }
    float getBatteryVoltage() const { return batteryVoltage; }
    int getEngineRpm() const { return engineRpm; }
    int getVehicleSpeed() const { return vehicleSpeed; }
    int getCoolantTemp() const { return coolantTemp; }
    int getThrottlePos() const { return throttlePos; }
    bool isEcuConnected() const { return ecuConnected; }
    unsigned long getLastRpmTime() const { return lastRpmTime; }
    const std::vector<std::string>& getActiveDtcs() const { return activeDtcs; }

    // OBD-II CAN response generator (Mode 01 and Mode 03)
    bool requestPID(uint8_t pid, uint8_t* outResponseDlc8) const;
    bool requestMode03DTCs(uint8_t* outResponseDlc8) const;

    // Diagnostic evaluation helpers
    EngineStatus evaluateEngineStatus(unsigned long currentTime) const;
    std::string evaluateWarnings(EngineStatus status) const;
};

#endif
