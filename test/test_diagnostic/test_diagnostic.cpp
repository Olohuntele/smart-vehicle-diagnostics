#include <unity.h>
#include "diagnostic_engine.h"
#include "virtual_ecu.h"

void setUp(void) {}
void tearDown(void) {}

// Existing 7 Engine-State & OBD-II Unit Tests
void test_engine_status_running(void) {
    unsigned long now = 10000;
    unsigned long lastRpmTime = 9500;
    EngineStatus status = determineEngineStatus(14.2f, true, now, lastRpmTime, 850, true);
    TEST_ASSERT_EQUAL(ENGINE_RUNNING, status);
}

void test_engine_status_stopped(void) {
    unsigned long now = 10000;
    unsigned long lastRpmTime = 9500;
    EngineStatus status = determineEngineStatus(12.6f, true, now, lastRpmTime, 0, true);
    TEST_ASSERT_EQUAL(ENGINE_STOPPED, status);
}

void test_engine_status_unknown(void) {
    unsigned long now = 10000;
    unsigned long lastRpmTime = 5000;
    EngineStatus status = determineEngineStatus(13.1f, true, now, lastRpmTime, 850, false);
    TEST_ASSERT_EQUAL(ENGINE_UNKNOWN, status);
}

void test_engine_status_ignition_off(void) {
    unsigned long now = 10000;
    unsigned long lastRpmTime = 9500;
    EngineStatus status = determineEngineStatus(12.6f, false, now, lastRpmTime, 850, true);
    TEST_ASSERT_EQUAL(ENGINE_STOPPED, status);
}

void test_obd_decoding_rpm(void) {
    uint8_t data[8] = {0x04, 0x41, 0x0C, 0x0D, 0xDC, 0x00, 0x00, 0x00};
    int rpm = 0, coolant = 0, speed = 0, throttle = 0;
    decodeOBDResponse(0x0C, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(887, rpm);
}

void test_obd_decoding_coolant(void) {
    uint8_t data[8] = {0x03, 0x41, 0x05, 0x82, 0x00, 0x00, 0x00, 0x00};
    int rpm = 0, coolant = 0, speed = 0, throttle = 0;
    decodeOBDResponse(0x05, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(90, coolant);
}

void test_dtc_decoding(void) {
    char dtc[6];
    bool res = decodeDTCBytes(0x03, 0x00, dtc);
    TEST_ASSERT_TRUE(res);
    TEST_ASSERT_EQUAL_STRING("P0300", dtc);
}

void test_dtc_decoding_code_formats(void) {
    char dtc[6];

    TEST_ASSERT_TRUE(decodeDTCBytes(0x01, 0x71, dtc));
    TEST_ASSERT_EQUAL_STRING("P0171", dtc);
    TEST_ASSERT_TRUE(decodeDTCBytes(0x20, 0x00, dtc));
    TEST_ASSERT_EQUAL_STRING("P2000", dtc);
    TEST_ASSERT_TRUE(decodeDTCBytes(0x40, 0x35, dtc));
    TEST_ASSERT_EQUAL_STRING("C0035", dtc);
    TEST_ASSERT_TRUE(decodeDTCBytes(0x92, 0x34, dtc));
    TEST_ASSERT_EQUAL_STRING("B1234", dtc);
    TEST_ASSERT_TRUE(decodeDTCBytes(0xC1, 0x00, dtc));
    TEST_ASSERT_EQUAL_STRING("U0100", dtc);
    TEST_ASSERT_FALSE(decodeDTCBytes(0x00, 0x00, dtc));
}

void test_obd_decoding_speed_throttle_and_coolant(void) {
    uint8_t data[8] = {};
    int rpm = 0, coolant = -1, speed = 0, throttle = -1;

    data[3] = 100;
    decodeOBDResponse(0x0D, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(100, speed);

    data[3] = 0xFF;
    decodeOBDResponse(0x11, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(100, throttle);

    data[3] = 0x00;
    decodeOBDResponse(0x11, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(0, throttle);

    data[3] = 0x28;
    decodeOBDResponse(0x05, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(0, coolant);
}

void test_obd_decoding_invalid_input_preserves_values(void) {
    uint8_t data[8] = {};
    int rpm = 1234, coolant = 25, speed = 60, throttle = 40;

    decodeOBDResponse(0x0C, data, 3, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(1234, rpm);

    decodeOBDResponse(0x99, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(1234, rpm);
    TEST_ASSERT_EQUAL(25, coolant);
    TEST_ASSERT_EQUAL(60, speed);
    TEST_ASSERT_EQUAL(40, throttle);
}

// New Automated Virtual Vehicle Simulator Tests
void test_sim_scenario_normal(void) {
    VirtualVehicleSimulator sim;
    sim.setScenario(SCENARIO_NORMAL);
    TEST_ASSERT_TRUE(sim.isIgnitionOn());
    TEST_ASSERT_TRUE(sim.isEcuConnected());
    TEST_ASSERT_EQUAL(ENGINE_RUNNING, sim.evaluateEngineStatus(10000));

    uint8_t response[8];
    bool success = sim.requestPID(0x0C, response);
    TEST_ASSERT_TRUE(success);
    int rpm = 0, coolant = 0, speed = 0, throttle = 0;
    decodeOBDResponse(0x0C, response, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(850, rpm);
}

void test_sim_scenario_weak_batt(void) {
    VirtualVehicleSimulator sim;
    sim.setScenario(SCENARIO_WEAK_BATT);
    TEST_ASSERT_TRUE(sim.getBatteryVoltage() < 11.5f);
    std::string warning = sim.evaluateWarnings(sim.evaluateEngineStatus(10000));
    TEST_ASSERT_TRUE(warning.find("CRITICAL") != std::string::npos);
}

void test_sim_scenario_alt_fail(void) {
    VirtualVehicleSimulator sim;
    sim.setScenario(SCENARIO_ALT_FAIL);
    EngineStatus status = sim.evaluateEngineStatus(10000);
    TEST_ASSERT_EQUAL(ENGINE_RUNNING, status);
    std::string warning = sim.evaluateWarnings(status);
    TEST_ASSERT_TRUE(warning.find("Alternator Failure") != std::string::npos);
}

void test_sim_scenario_ecu_loss(void) {
    VirtualVehicleSimulator sim;
    sim.setScenario(SCENARIO_ECU_LOSS);
    TEST_ASSERT_FALSE(sim.isEcuConnected());
    EngineStatus status = sim.evaluateEngineStatus(10000);
    TEST_ASSERT_EQUAL(ENGINE_UNKNOWN, status); // Stale RPM + high voltage fallback
}

void test_sim_scenario_dtcs(void) {
    VirtualVehicleSimulator sim;
    sim.setScenario(SCENARIO_DTCS);
    uint8_t response[8];
    bool success = sim.requestMode03DTCs(response);
    TEST_ASSERT_TRUE(success);
    TEST_ASSERT_EQUAL(2, response[2]); // 2 DTCs
    
    char dtcStr[6];
    bool decoded1 = decodeDTCBytes(response[3], response[4], dtcStr);
    TEST_ASSERT_TRUE(decoded1);
    TEST_ASSERT_EQUAL_STRING("P0300", dtcStr);
}

int main(int argc, char **argv) {
    UNITY_BEGIN();
    // Existing 7 tests
    RUN_TEST(test_engine_status_running);
    RUN_TEST(test_engine_status_stopped);
    RUN_TEST(test_engine_status_unknown);
    RUN_TEST(test_engine_status_ignition_off);
    RUN_TEST(test_obd_decoding_rpm);
    RUN_TEST(test_obd_decoding_coolant);
    RUN_TEST(test_dtc_decoding);
    RUN_TEST(test_dtc_decoding_code_formats);
    RUN_TEST(test_obd_decoding_speed_throttle_and_coolant);
    RUN_TEST(test_obd_decoding_invalid_input_preserves_values);
    // New simulator tests
    RUN_TEST(test_sim_scenario_normal);
    RUN_TEST(test_sim_scenario_weak_batt);
    RUN_TEST(test_sim_scenario_alt_fail);
    RUN_TEST(test_sim_scenario_ecu_loss);
    RUN_TEST(test_sim_scenario_dtcs);
    return UNITY_END();
}
