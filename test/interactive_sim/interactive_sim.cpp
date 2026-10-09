#include <iostream>
#include <string>
#include "virtual_ecu.h"
#include "diagnostic_engine.h"

int main() {
    VirtualVehicleSimulator sim;
    int choice = -1;

    while (choice != 0) {
        std::cout << "\n========================================\n";
        std::cout << "   MYCAR-DOC VIRTUAL VEHICLE SIMULATOR  \n";
        std::cout << "========================================\n";
        std::cout << "1. Normal Engine Operation\n";
        std::cout << "2. Engine Stopped\n";
        std::cout << "3. Weak Battery (<11.5V)\n";
        std::cout << "4. Alternator Failure (<13.0V while running)\n";
        std::cout << "5. ECU Communication Loss\n";
        std::cout << "6. ECU Communication Recovery\n";
        std::cout << "7. Engine Fault Codes (P0300, P0420)\n";
        std::cout << "0. Exit\n";
        std::cout << "Select scenario [0-7]: ";
        
        if (!(std::cin >> choice)) {
            std::cout << "Invalid input. Exiting.\n";
            break;
        }

        if (choice == 0) {
            std::cout << "Exiting simulator...\n";
            break;
        }

        if (choice < 1 || choice > 7) {
            std::cout << "Invalid selection. Please choose between 0 and 7.\n";
            continue;
        }

        VehicleScenario scenario = (VehicleScenario)choice;
        sim.setScenario(scenario);

        unsigned long currentTime = 10000;
        EngineStatus status = sim.evaluateEngineStatus(currentTime);
        std::string warning = sim.evaluateWarnings(status);

        std::cout << "\n========================================\n";
        std::cout << "          SIMULATION TELEMETRY          \n";
        std::cout << "========================================\n";
        std::cout << "Ignition Status      : " << (sim.isIgnitionOn() ? "ON" : "OFF") << "\n";
        std::cout << "Battery Voltage      : " << sim.getBatteryVoltage() << " V\n";
        std::cout << "Engine RPM           : " << sim.getEngineRpm() << " RPM\n";
        std::cout << "Vehicle Speed        : " << sim.getVehicleSpeed() << " km/h\n";
        std::cout << "Coolant Temperature  : " << sim.getCoolantTemp() << " C\n";
        std::cout << "Throttle Position    : " << sim.getThrottlePos() << " %\n";
        std::cout << "ECU Communication    : " << (sim.isEcuConnected() ? "CONNECTED" : "LOST") << "\n";
        
        std::cout << "DTCs Active          : ";
        const auto& dtcs = sim.getActiveDtcs();
        if (dtcs.empty()) {
            std::cout << "None\n";
        } else {
            for (const auto& d : dtcs) std::cout << d << " ";
            std::cout << "\n";
        }

        std::cout << "Interpreted State    : ";
        switch (status) {
            case ENGINE_RUNNING: std::cout << "ENGINE_RUNNING\n"; break;
            case ENGINE_STOPPED: std::cout << "ENGINE_STOPPED\n"; break;
            case ENGINE_UNKNOWN: std::cout << "ENGINE_UNKNOWN (Stale RPM / ECU Lost)\n"; break;
        }
        std::cout << "System Warning       : " << warning << "\n";
        std::cout << "========================================\n";
    }
    return 0;
}
