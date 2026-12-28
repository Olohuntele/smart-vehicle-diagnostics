#include <Arduino.h>
#include <SPI.h>
#include <Wire.h>
#include <LiquidCrystal_I2C.h>
#include <mcp2515.h>
#include "obd_codes.h"
#include "diagnostic_engine.h"

// System States
enum SystemState {
  STATE_BOOT,
  STATE_LIVE_TELEMETRY,
  STATE_FAULT_ALERT,
  STATE_SLEEP
};

SystemState currentState = STATE_BOOT;

// Configuration & Timers
const unsigned long IDLE_TIMEOUT = 60000; // 60 seconds of inactivity triggers Sleep
unsigned long lastActivityTime = 0;
unsigned long telemetryInterval = 2500;   // 2.5 seconds telemetry delay
unsigned long lastTelemetryTime = 0;
unsigned long dtcScanInterval = 15000;    // 15 seconds DTC scan interval
unsigned long lastDtcScanTime = 0;
String inputBuffer = "";

// Hardware Pins & Telemetry Configuration
const int BATTERY_ADC_PIN = 34;    // GPIO 34 (ADC1_CH6) for battery voltage
const int IGNITION_SENSE_PIN = 35; // GPIO 35 for hardware ignition sense
const float VOLTAGE_DIVIDER_RATIO = 4.7f;
const int NUM_SAMPLES = 10;
float voltageSamples[NUM_SAMPLES];
int sampleIndex = 0;

// CAN Bus / MCP2515 Configuration (CS pin on GPIO 5)
struct can_frame canMsg;
MCP2515 mcp2515(5); // CS pin = 5

// LCD I2C Configuration (Address 0x27, 16 columns, 2 rows)
LiquidCrystal_I2C lcd(0x27, 16, 2);

// Live Telemetry Data Store & Freshness Tracking
int liveRPM = 0;
int liveCoolantTemp = -99;
int liveSpeed = 0;
int liveThrottle = 0;
unsigned long lastECUResponseTime = 0;
unsigned long lastValidRpmTime = 0;
bool ecuConnected = false;

// OBD-II PID Polling Sequencer (Mode 01)
const uint8_t OBD_PIDS[] = { 0x0C, 0x05, 0x0D, 0x11 }; // RPM, Coolant Temp, Speed, Throttle Position
const int NUM_PIDS = sizeof(OBD_PIDS) / sizeof(OBD_PIDS[0]);
int currentPIDIndex = 0;

// Function Prototypes
void handleBootState();
void handleTelemetryState();
void handleSleepState();
void processCode(String code);
void updateDisplay(const char* line1, const char* line2);
float readBatteryVoltage();
void checkBatteryHealth(float voltage, EngineStatus engineStatus);
void initCANBus();
void requestOBDPID(uint8_t pid);
void scanMode03DTCs();
void decodeAndProcessDTC(uint8_t byteA, uint8_t byteB);

void setup() {
  Serial.begin(115200);
  delay(500);

  // Check Wakeup Cause from Deep Sleep
  esp_sleep_wakeup_cause_t wakeup_cause = esp_sleep_get_wakeup_cause();
  Serial.print("\n[BOOT] Wakeup Cause: ");
  switch (wakeup_cause) {
    case ESP_SLEEP_WAKEUP_EXT0:
      Serial.println("Ignition Sense Trigger (EXT0) - Vehicle ON");
      break;
    case ESP_SLEEP_WAKEUP_TIMER:
      Serial.println("Periodic Timer Wake - Stationary Battery Health Check");
      break;
    default:
      Serial.println("Fresh Power-On / Hardware Reset");
      break;
  }

  // Initialize I2C and LCD
  Wire.begin(21, 22); // SDA = 21, SCL = 22 on ESP32
  lcd.init();
  lcd.backlight();
  lcd.clear();

  // Initialize Pins
  pinMode(BATTERY_ADC_PIN, INPUT);
  pinMode(IGNITION_SENSE_PIN, INPUT);
  for (int i = 0; i < NUM_SAMPLES; i++) {
    voltageSamples[i] = 12.6f;
  }
  
  // Initialize CAN Bus
  initCANBus();

  currentState = STATE_BOOT;
  handleBootState();
}

void loop() {
  // 1. Non-blocking Serial Reading
  while (Serial.available() > 0) {
    char c = (char)Serial.read();
    
    if (c == '\n' || c == '\r') {
      if (inputBuffer.length() > 0) {
        processCode(inputBuffer);
        inputBuffer = "";
        lastActivityTime = millis();
      }
    } else {
      inputBuffer += c;
    }
  }

  // Check incoming CAN messages from ECU (0x7E8 to 0x7EF)
  if (mcp2515.readMessage(&canMsg) == MCP2515::ERROR_OK) {
    lastActivityTime = millis();
    if (canMsg.can_id >= 0x7E8 && canMsg.can_id <= 0x7EF) {
      lastECUResponseTime = millis();
      ecuConnected = true;

      // Check Mode 01 PID Response (Service 0x41)
      if (canMsg.can_dlc >= 3 && canMsg.data[1] == 0x41) {
        uint8_t pid = canMsg.data[2];
        if (pid == 0x0C) {
          int oldRpm = liveRPM;
          decodeOBDResponse(pid, canMsg.data, canMsg.can_dlc, liveRPM, liveCoolantTemp, liveSpeed, liveThrottle);
          if (liveRPM != oldRpm || liveRPM > 0) {
            lastValidRpmTime = millis();
          }
        } else {
          decodeOBDResponse(pid, canMsg.data, canMsg.can_dlc, liveRPM, liveCoolantTemp, liveSpeed, liveThrottle);
        }
      }
      // Check Mode 03 DTC Response (Service 0x43)
      else if (canMsg.can_dlc >= 2 && canMsg.data[1] == 0x43) {
        uint8_t dtcCount = canMsg.data[2];
        Serial.print("[CAN RX] Mode 03 DTC Response - Fault count: ");
        Serial.println(dtcCount);

        uint8_t dtcsThatFit = canMsg.can_dlc > 3 ? (canMsg.can_dlc - 3) / 2 : 0;
        if (dtcCount > dtcsThatFit) {
          Serial.print("[CAN RX] WARNING: ECU reports ");
          Serial.print(dtcCount);
          Serial.print(" DTCs but only ");
          Serial.print(dtcsThatFit);
          Serial.println(" fit in this single frame; list is INCOMPLETE (multi-frame not supported)");
        }
        
        for (int i = 0; i < dtcCount && (3 + i * 2 + 1) < canMsg.can_dlc; i++) {
          uint8_t byteA = canMsg.data[3 + (i * 2)];
          uint8_t byteB = canMsg.data[3 + (i * 2) + 1];
          decodeAndProcessDTC(byteA, byteB);
        }
      }
    }
  }

  // Check ECU communication timeout (5 seconds without response marks ECU offline)
  if (ecuConnected && (millis() - lastECUResponseTime > 5000)) {
    ecuConnected = false;
    liveRPM = 0;
  }

  // 2. State Machine Execution
  switch (currentState) {
    case STATE_BOOT:
      currentState = STATE_LIVE_TELEMETRY;
      lastActivityTime = millis();
      break;

    case STATE_LIVE_TELEMETRY:
      // Periodic Telemetry PID request (round-robin)
      if (millis() - lastTelemetryTime > telemetryInterval) {
        handleTelemetryState();
        lastTelemetryTime = millis();
      }

      // Periodic Mode 03 DTC scan (every 15 seconds)
      if (millis() - lastDtcScanTime > dtcScanInterval) {
        scanMode03DTCs();
        lastDtcScanTime = millis();
      }
      
      // Check idle timeout or ignition off (only when engine is confirmed stopped)
      {
        float currentVolt = readBatteryVoltage();
        bool ignitionOn = (digitalRead(IGNITION_SENSE_PIN) == HIGH);
        EngineStatus currentStatus = determineEngineStatus(currentVolt, ignitionOn, millis(), lastValidRpmTime, liveRPM, ecuConnected);
        bool ignitionOff = !ignitionOn;

        if (ignitionOff || (millis() - lastActivityTime > IDLE_TIMEOUT && currentStatus == ENGINE_STOPPED)) {
          currentState = STATE_SLEEP;
        }
      }
      break;

    case STATE_FAULT_ALERT:
      if (millis() - lastActivityTime > 10000) {
        currentState = STATE_LIVE_TELEMETRY;
        updateDisplay("TELEMETRY", "Resuming live...");
      }
      break;

    case STATE_SLEEP:
      handleSleepState();
      break;
  }
}

void initCANBus() {
  SPI.begin(18, 19, 23, 5); // SCK, MISO, MOSI, CS for ESP32 SPI
  mcp2515.reset();
  if (mcp2515.setBitrate(CAN_500KBPS, MCP_8MHZ) == MCP2515::ERROR_OK) {
    Serial.println("[CAN] MCP2515 Initialized at 500kbps successfully.");
    mcp2515.setNormalMode();
  } else {
    Serial.println("[CAN] MCP2515 Initialization Failed! Check SPI wiring / hardware.");
  }
}

void requestOBDPID(uint8_t pid) {
  struct can_frame requestFrame;
  requestFrame.can_id = 0x7DF; // OBD-II broadcast ID
  requestFrame.can_dlc = 8;
  requestFrame.data[0] = 0x02; // Number of additional data bytes
  requestFrame.data[1] = 0x01; // Mode 1 (Current Data)
  requestFrame.data[2] = pid;  // Requested PID
  requestFrame.data[3] = 0x00;
  requestFrame.data[4] = 0x00;
  requestFrame.data[5] = 0x00;
  requestFrame.data[6] = 0x00;
  requestFrame.data[7] = 0x00;

  mcp2515.sendMessage(&requestFrame);
  Serial.print("[CAN TX] Requested PID 0x");
  if (pid < 0x10) Serial.print("0");
  Serial.println(pid, HEX);
}

void scanMode03DTCs() {
  struct can_frame dtcRequest;
  dtcRequest.can_id = 0x7DF;
  dtcRequest.can_dlc = 8;
  dtcRequest.data[0] = 0x01; // Number of bytes
  dtcRequest.data[1] = 0x03; // Mode 03 (Request Diagnostic Trouble Codes)
  dtcRequest.data[2] = 0x00;
  dtcRequest.data[3] = 0x00;
  dtcRequest.data[4] = 0x00;
  dtcRequest.data[5] = 0x00;
  dtcRequest.data[6] = 0x00;
  dtcRequest.data[7] = 0x00;

  mcp2515.sendMessage(&dtcRequest);
  Serial.println("[CAN TX] Sent Mode 03 DTC Scan Request");
}

void decodeAndProcessDTC(uint8_t byteA, uint8_t byteB) {
  char dtcStr[6];
  if (decodeDTCBytes(byteA, byteB, dtcStr)) {
    Serial.print("[DTC DECODE] Extracted DTC: ");
    Serial.println(dtcStr);
    processCode(String(dtcStr));
  }
}

void handleBootState() {
  Serial.println("\n========================================");
  Serial.println("   MYCAR-DOC - VEHICLE DIAGNOSTIC HUB   ");
  Serial.println("========================================");
  Serial.println("System Initializing & Starting CAN Bus...\n");
  updateDisplay("MYCAR-DOC HUB", "System Online");
}

float readBatteryVoltage() {
  int rawADC = analogRead(BATTERY_ADC_PIN);
  float pinVoltage = (rawADC / 4095.0f) * 3.3f;
  float measuredVoltage = pinVoltage * VOLTAGE_DIVIDER_RATIO;
  
  voltageSamples[sampleIndex] = measuredVoltage;
  sampleIndex = (sampleIndex + 1) % NUM_SAMPLES;
  
  float sum = 0;
  for (int i = 0; i < NUM_SAMPLES; i++) {
    sum += voltageSamples[i];
  }
  return sum / NUM_SAMPLES;
}

void checkBatteryHealth(float voltage, EngineStatus engineStatus) {
  Serial.print("[BATTERY] Voltage: ");
  Serial.print(voltage, 2);
  Serial.print(" V | Engine Status: ");
  switch (engineStatus) {
    case ENGINE_RUNNING: Serial.println("RUNNING"); break;
    case ENGINE_STOPPED: Serial.println("STOPPED"); break;
    case ENGINE_UNKNOWN: Serial.println("UNKNOWN (Stale RPM / ECU Lost)"); break;
  }

  if (voltage < 11.5f) {
    Serial.println("🚨 CRITICAL VOLTAGE ALERT: Risk of no-start condition!");
    updateDisplay("CRIT ALERT!", "Batt < 11.5V");
  } else if (engineStatus == ENGINE_STOPPED && voltage < 12.0f) {
    Serial.println("⚠️ Low Battery Warning: Battery is below 12.0V.");
    updateDisplay("LOW BATTERY", "Charge Soon");
  } else if ((engineStatus == ENGINE_RUNNING || engineStatus == ENGINE_UNKNOWN) && voltage < 13.0f) {
    Serial.println("⚠️ Alternator Failure Warning: Charging voltage below 13.0V while operating.");
    updateDisplay("ALT FAULT", "Check Alternator");
  }
}

void handleTelemetryState() {
  float battVoltage = readBatteryVoltage();
  bool ignitionOn = (digitalRead(IGNITION_SENSE_PIN) == HIGH);
  EngineStatus engineStatus = determineEngineStatus(battVoltage, ignitionOn, millis(), lastValidRpmTime, liveRPM, ecuConnected);

  Serial.println("\n[ECU POLL] Requesting Live Telemetry...");
  checkBatteryHealth(battVoltage, engineStatus);

  // Poll next PID in round-robin sequence
  uint8_t pidToRequest = OBD_PIDS[currentPIDIndex];
  requestOBDPID(pidToRequest);
  currentPIDIndex = (currentPIDIndex + 1) % NUM_PIDS;

  // Update Display with real live telemetry or fallback
  char line2Buf[17];
  if (ecuConnected && liveCoolantTemp > -40) {
    snprintf(line2Buf, sizeof(line2Buf), "B:%.1fV R:%d T:%dC", battVoltage, liveRPM, liveCoolantTemp);
  } else {
    snprintf(line2Buf, sizeof(line2Buf), "B:%.1fV ECU:Wait", battVoltage);
  }
  updateDisplay("LIVE TELEMETRY", line2Buf);
}

void processCode(String code) {
  code.trim();
  bool found = false;
  
  for (int i = 0; i < FAULT_COUNT; i++) {
    if (code.equalsIgnoreCase(FAULT_DATABASE[i].code)) {
      currentState = STATE_FAULT_ALERT;
      lastActivityTime = millis();
      
      Serial.println("\n----------------------------------------");
      Serial.print("DTC Detected: ");
      Serial.print(FAULT_DATABASE[i].code);
      Serial.print(" ");
      Serial.println(FAULT_DATABASE[i].tierTag);
      Serial.print("Description: ");
      Serial.println(FAULT_DATABASE[i].description);
      Serial.print("Layman Advice: ");
      Serial.println(FAULT_DATABASE[i].laymanAdvice);
      Serial.println("----------------------------------------\n");
      
      updateDisplay(FAULT_DATABASE[i].code, FAULT_DATABASE[i].description);
      found = true;
      break;
    }
  }
  
  if (!found) {
    Serial.println("\n----------------------------------------");
    Serial.print("Incoming Code: ");
    Serial.println(code);
    Serial.println("👉 Unrecognized powertrain code.");
    Serial.println("----------------------------------------\n");
    
    updateDisplay("UNKNOWN CODE", code.c_str());
  }
}

void updateDisplay(const char* line1, const char* line2) {
  lcd.clear();
  lcd.setCursor(0, 0);
  lcd.print(line1);
  lcd.setCursor(0, 1);
  lcd.print(line2);

  Serial.print("[LCD DISPLAY] Line 1: ");
  Serial.print(line1);
  Serial.print(" | Line 2: ");
  Serial.println(line2);
}

void handleSleepState() {
  Serial.println("\n[POWER MANAGEMENT] No activity or Ignition OFF detected. Entering Deep Sleep...");
  Serial.flush();
  
  // Turn off LCD backlight to save battery
  lcd.noBacklight();
  updateDisplay("SYSTEM SLEEP", "Battery Protected");

  // Put MCP2515 CAN controller into low-power sleep mode
  mcp2515.setSleepMode();
  Serial.println("[POWER MANAGEMENT] MCP2515 placed in sleep mode.");

  // Configure Wake-up Sources:
  // 1. Timer wakeup every 5 minutes for stationary battery health check
  esp_sleep_enable_timer_wakeup(5 * 60 * 1000000ULL);

  // 2. Ext0 GPIO wakeup on Ignition Sense pin (GPIO 35 goes HIGH when ignition turns ON)
  esp_sleep_enable_ext0_wakeup(GPIO_NUM_35, 1);

  Serial.println("[POWER MANAGEMENT] ESP32 Deep Sleep initiated.");
  Serial.flush();

  // Enter ESP32 Deep Sleep Mode
  esp_deep_sleep_start();
}
