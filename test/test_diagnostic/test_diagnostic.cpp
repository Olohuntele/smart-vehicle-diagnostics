#include <unity.h>
#include "diagnostic_engine.h"

void setUp(void) {}
void tearDown(void) {}

void test_engine_status_running(void) {
    // Test 1: Ignition ON, RPM = 850 (fresh), Battery = 14.2V -> ENGINE_RUNNING
    unsigned long now = 10000;
    unsigned long lastRpmTime = 9500; // age 500ms (< 3000ms)
    EngineStatus status = determineEngineStatus(14.2f, true, now, lastRpmTime, 850, true);
    TEST_ASSERT_EQUAL(ENGINE_RUNNING, status);
}

void test_engine_status_stopped(void) {
    // Test 2: Ignition ON, RPM = 0, Battery = 12.6V -> ENGINE_STOPPED
    unsigned long now = 10000;
    unsigned long lastRpmTime = 9500;
    EngineStatus status = determineEngineStatus(12.6f, true, now, lastRpmTime, 0, true);
    TEST_ASSERT_EQUAL(ENGINE_STOPPED, status);
}

void test_engine_status_unknown(void) {
    // Test 3: Ignition ON, ECU disconnected, RPM stale (>3s), Battery = 13.1V -> ENGINE_UNKNOWN
    unsigned long now = 10000;
    unsigned long lastRpmTime = 5000; // age 5000ms (> 3000ms)
    EngineStatus status = determineEngineStatus(13.1f, true, now, lastRpmTime, 850, false);
    TEST_ASSERT_EQUAL(ENGINE_UNKNOWN, status);
}

void test_engine_status_ignition_off(void) {
    // Test 6: Ignition OFF -> ENGINE_STOPPED
    unsigned long now = 10000;
    unsigned long lastRpmTime = 9500;
    EngineStatus status = determineEngineStatus(12.6f, false, now, lastRpmTime, 850, true);
    TEST_ASSERT_EQUAL(ENGINE_STOPPED, status);
}

void test_obd_decoding_rpm(void) {
    uint8_t data[8] = {0x04, 0x41, 0x0C, 0x0D, 0xDC, 0x00, 0x00, 0x00}; // RPM = 3548 / 4 = 887
    int rpm = 0, coolant = 0, speed = 0, throttle = 0;
    decodeOBDResponse(0x0C, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(887, rpm);
}

void test_obd_decoding_coolant(void) {
    uint8_t data[8] = {0x03, 0x41, 0x05, 0x82, 0x00, 0x00, 0x00, 0x00}; // Coolant = 130 - 40 = 90
    int rpm = 0, coolant = 0, speed = 0, throttle = 0;
    decodeOBDResponse(0x05, data, 8, rpm, coolant, speed, throttle);
    TEST_ASSERT_EQUAL(90, coolant);
}

void test_dtc_decoding(void) {
    char dtc[6];
    // P0300: byteA = 0x03, byteB = 0x00
    bool res = decodeDTCBytes(0x03, 0x00, dtc);
    TEST_ASSERT_TRUE(res);
    TEST_ASSERT_EQUAL_STRING("P0300", dtc);
}

int main(int argc, char **argv) {
    UNITY_BEGIN();
    RUN_TEST(test_engine_status_running);
    RUN_TEST(test_engine_status_stopped);
    RUN_TEST(test_engine_status_unknown);
    RUN_TEST(test_engine_status_ignition_off);
    RUN_TEST(test_obd_decoding_rpm);
    RUN_TEST(test_obd_decoding_coolant);
    RUN_TEST(test_dtc_decoding);
    return UNITY_END();
}
