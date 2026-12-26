#include <WiFi.h>
#include <DHT.h>
#include <MFRC522.h>
#include <ESP32Servo.h>
#include <Wire.h>
#include <LiquidCrystal_I2C.h>
#include <Arduino.h>



#include <SPI.h>
#include "secrets.h"

// ---------- Pins ----------
#define DHTPIN 15
#define DHTTYPE DHT11
#define WATER_SENSOR_PIN 27
#define FAN_PIN 25
#define LED_PIN 26
#define BUTTON_LED_PIN 33     // Example: Connect one push button to GPIO33 for LED manual
#define BUTTON_FAN_PIN 32     // Example: Connect another push button to GPIO32 for Fan manual

LiquidCrystal_I2C lcd(0x27, 16, 2);  // Most I2C 1602A LCDs use 0x27

unsigned long lastLcdUpdate = 0;
const unsigned long lcdUpdateInterval = 2000; // Update every 2 seconds

// RFID RC522 pins (SPI)
#define SS_PIN    5
#define RST_PIN   4
#define MOSI_PIN  23
#define MISO_PIN  19
#define SCK_PIN   18

//RGB pins
#define RED_PIN   2
#define GREEN_PIN 16
#define BLUE_PIN  17

// Servo
#define SERVO_PIN 13

// ---------- Globals ----------
DHT dht(DHTPIN, DHTTYPE);
WiFiServer server(80);
Servo doorServo;

MFRC522 rfid(SS_PIN, RST_PIN); // Create MFRC522 instance

float HIGH_THRESHOLD = 30.0;  // Fan ON above this
float LOW_THRESHOLD = 20.0;   // Fan OFF below this

bool fanState = false;
bool ledState = false;
bool doorLocked = true;
bool waterDetected = false;

// No RFID cards are enabled until configured locally.
#ifdef AUTHORIZED_CARDS
const byte allowedUIDs[][4] = AUTHORIZED_CARDS;
const int NUM_ALLOWED_CARDS = sizeof(allowedUIDs) / sizeof(allowedUIDs[0]);
#else
const byte allowedUIDs[1][4] = {};
const int NUM_ALLOWED_CARDS = 0;
#endif

void lockDoor();
void unlockDoor();
void setRGB(int r, int g, int b);


// -------------- Setup --------------
void setup() {
  Serial.begin(115200);


  // Pin modes
  pinMode(FAN_PIN, OUTPUT);
  pinMode(LED_PIN, OUTPUT);
  pinMode(WATER_SENSOR_PIN, INPUT);
  pinMode(BUTTON_LED_PIN, INPUT_PULLUP);
  pinMode(BUTTON_FAN_PIN, INPUT_PULLUP);

  Wire.begin(21, 22);
  lcd.init();
  //lcd.begin(16, 2);   // For a 16x2 LCD
  lcd.backlight();
  lcd.setCursor(0, 0);
  lcd.print("Smart Home Ready");
  delay(2000);
  lcd.clear();


  // Initial states
  digitalWrite(FAN_PIN, LOW);
  digitalWrite(LED_PIN, LOW);

  // PWM channels for RGB
  const int redChannel = 0;
  const int greenChannel = 1;
  const int blueChannel = 2;
  const int pwmFreq = 5000;
  const int pwmResolution = 8;

  ledcSetup(redChannel, pwmFreq, pwmResolution);
  ledcAttachPin(RED_PIN, redChannel);

  ledcSetup(greenChannel, pwmFreq, pwmResolution);
  ledcAttachPin(GREEN_PIN, greenChannel);

  ledcSetup(blueChannel, pwmFreq, pwmResolution);
  ledcAttachPin(BLUE_PIN, blueChannel);

  pinMode(WATER_SENSOR_PIN, INPUT);
  
  // Init servo
  doorServo.attach(SERVO_PIN);


  // Init DHT
  dht.begin();

  // Init SPI for RFID
  SPI.begin(SCK_PIN, MISO_PIN, MOSI_PIN, SS_PIN);
  rfid.PCD_Init();

  // Obtain a local address over DHCP.
  WiFi.begin(ssid, password);
Serial.print("Connecting to WiFi");

unsigned long startAttemptTime = millis();
const unsigned long wifiTimeout = 15000; // 15 seconds

while (WiFi.status() != WL_CONNECTED && millis() - startAttemptTime < wifiTimeout) {
  delay(500);
  Serial.print(".");
}

if (WiFi.status() == WL_CONNECTED) {
  Serial.println("\n✅ WiFi connected! IP: " + WiFi.localIP().toString());
} else {
  Serial.println("\n❌ WiFi not connected, continuing in offline mode.");
}


  server.begin();
}

// -------------- Loop --------------
void loop() {
  // --- Sensor Readings ---
  float currentTemp = dht.readTemperature();
  float currentHumidity = dht.readHumidity();



    // --- Fan Automation Logic ---
  if (!isnan(currentTemp)) {
    if (currentTemp >= HIGH_THRESHOLD && !fanState) {
      digitalWrite(FAN_PIN, HIGH);
      fanState = true;
      Serial.println("🚀 Fan turned ON (High Threshold Reached)");
    } 
    else if (currentTemp <= LOW_THRESHOLD && fanState) {
      digitalWrite(FAN_PIN, LOW);
      fanState = false;
      Serial.println("🛑 Fan turned OFF (Low Threshold Reached)");
    }
  }


  // --- Manual Push Button for LED ---
  if (digitalRead(BUTTON_LED_PIN) == LOW) {
    ledState = !ledState;
    digitalWrite(LED_PIN, ledState ? HIGH : LOW);
    delay(200); // debounce
  }

  // --- Manual Push Button for Fan ---
  if (digitalRead(BUTTON_FAN_PIN) == LOW) {
    fanState = !fanState;
    digitalWrite(FAN_PIN, fanState ? HIGH : LOW);
    delay(200); // debounce
  }

  // --- Water Detection & RGB Siren ---
  int waterState = digitalRead(WATER_SENSOR_PIN);

  if (waterState == HIGH) { // (Adjust to LOW if sensor is inverted)
    if (!waterDetected) {
      waterDetected = true;
      Serial.println("⚠️ Water Detected!");
    }
    // RGB Siren: cycle colors as long as water is present
    setRGB(255, 0, 0);  // Red
    delay(200);
    setRGB(0, 255, 0);  // Green
    delay(200);
    setRGB(0, 0, 255);  // Blue
    delay(200);
  } else {
    if (waterDetected) {
      waterDetected = false;
      Serial.println("✅ Water Cleared");
    }
    setRGB(0, 0, 0); // Turn OFF when no water
  }


  // --- RFID Door Control ---
  if (rfid.PICC_IsNewCardPresent() && rfid.PICC_ReadCardSerial()) {
    bool allowed = false;
    for (int card = 0; rfid.uid.size == 4 && card < NUM_ALLOWED_CARDS; card++) {
      bool match = true;
      for (int b = 0; b < 4; b++) {
        if (rfid.uid.uidByte[b] != allowedUIDs[card][b]) {
          match = false;
          break;
        }
      }
      if (match) {
        allowed = true;
        break;
      }
    }

  if (allowed) {
    unlockDoor();
    Serial.println("🟢 Door Unlocked by RFID");
    // Update LCD for access granted
    lcd.setCursor(0, 1);
    lcd.print("Access Granted   ");
    delay(10000); // Door remains unlocked for 3 seconds
    lockDoor();
    lcd.setCursor(0, 1);
    lcd.print("Door Locked      ");
    Serial.println("🔴 Door Locked");
    delay(1000); // Briefly show "Door Locked"
  } else {
    // Access denied
    lcd.setCursor(0, 1);
    lcd.print("Access Denied    ");
    Serial.println("🔒 Access Denied");
    delay(2000); // Show message for 2 sec
  }

  rfid.PICC_HaltA();
  rfid.PCD_StopCrypto1();
  }


  if (millis() - lastLcdUpdate >= lcdUpdateInterval) {
  lastLcdUpdate = millis();

  static int lcdMsgState = 0;
  const int lcdMsgCount = 4;
  lcdMsgState = (lcdMsgState + 1) % lcdMsgCount;

  // Row 0: Sensor data
  lcd.setCursor(0, 0);
  lcd.print("                ");
  lcd.setCursor(0, 0);
  lcd.print("T:");
  if (!isnan(currentTemp)) {
    lcd.print(currentTemp, 1);
    lcd.print((char)223);
    lcd.print("C ");
  } else {
    lcd.print("--.-C ");
  }
  lcd.print("H:");
  if (!isnan(currentHumidity)) {
    lcd.print(currentHumidity, 0);
    lcd.print("% ");
  } else {
    lcd.print("--% ");
  }

  // Row 1: Status/messages
  lcd.setCursor(0, 1);
  lcd.print("                ");
  lcd.setCursor(0, 1);

  if (waterDetected && lcdMsgState == 0) {
    lcd.print("WATER ALERT!   ");
  } else if (!doorLocked && lcdMsgState == 1) {
    lcd.print("DOOR:Open      ");
  } else if (fanState && lcdMsgState == 2) {
    lcd.print("Fan:ON         ");
  } else if (ledState && lcdMsgState == 3) {
    lcd.print("LED:ON         ");
  } else if (!waterDetected && doorLocked && !fanState && !ledState) {
    lcd.print("All:OK         ");
  }
  }




  // --- Handle HTTP Client ---
  WiFiClient client = server.available();
  if (client) {
    String req = "";
    while (client.connected()) {
      if (client.available()) {
        char c = client.read();
        req += c;
        if (c == '\n') {
          // -------- REST API ---------
          if (req.indexOf("GET /temperature") >= 0) {
            client.println("HTTP/1.1 200 OK");
            client.println("Content-type:application/json");
            client.println("Connection: close");
            client.println();
            client.printf("{\"temp\":%.2f,\"humidity\":%.2f,\"fanState\":%d}", 
                isnan(currentTemp)?0:currentTemp, 
                isnan(currentHumidity)?0:currentHumidity, 
                fanState ? 1 : 0);
          }
          else if (req.indexOf("GET /waterstatus") >= 0) {
            client.println("HTTP/1.1 200 OK");
            client.println("Content-type:text/plain");
            client.println("Connection: close");
            client.println();
            client.println(waterDetected ? "1" : "0");
          }
          else if (req.indexOf("GET /led?state=on") >= 0) {
            digitalWrite(LED_PIN, HIGH); ledState = true;
            client.println("HTTP/1.1 200 OK"); client.println(); client.println("LED ON");
          }
          else if (req.indexOf("GET /led?state=off") >= 0) {
            digitalWrite(LED_PIN, LOW); ledState = false;
            client.println("HTTP/1.1 200 OK"); client.println(); client.println("LED OFF");
          }
          else if (req.indexOf("GET /fan?state=on") >= 0) {
            digitalWrite(FAN_PIN, HIGH); fanState = true;
            client.println("HTTP/1.1 200 OK"); client.println(); client.println("FAN ON");
          }
          else if (req.indexOf("GET /fan?state=off") >= 0) {
            digitalWrite(FAN_PIN, LOW); fanState = false;
            client.println("HTTP/1.1 200 OK"); client.println(); client.println("FAN OFF");
          }
          else if (req.indexOf("GET /door?state=unlock") >= 0) {
            unlockDoor();
            client.println("HTTP/1.1 200 OK"); client.println(); client.println("Door Unlocked");
          }
          else if (req.indexOf("GET /door?state=lock") >= 0) {
            lockDoor();
            client.println("HTTP/1.1 200 OK"); client.println(); client.println("Door Locked");
          }
          else if (req.indexOf("GET /doorstatus") >= 0) {
            client.println("HTTP/1.1 200 OK"); client.println("Content-type:text/plain");
            client.println("Connection: close"); client.println();
            client.println(doorLocked ? "locked" : "unlocked");
          }
          // Threshold setting (GET /setThreshold?high=30&low=24)
          else if (req.indexOf("GET /setThreshold?") >= 0) {
            float newHigh = HIGH_THRESHOLD;
            float newLow = LOW_THRESHOLD;

            if (req.indexOf("high=") > 0 && req.indexOf("low=") > 0) {
              int highStart = req.indexOf("high=") + 5;
              int highEnd = req.indexOf("&", highStart);
              String highStr = req.substring(highStart, highEnd);

              int lowStart = req.indexOf("low=") + 4;
              int lowEnd = req.indexOf(' ', lowStart);
              String lowStr = req.substring(lowStart, lowEnd);

              newHigh = highStr.toFloat();
              newLow = lowStr.toFloat();

              if (newHigh > newLow) {
                HIGH_THRESHOLD = newHigh;
                LOW_THRESHOLD = newLow;
                client.println("HTTP/1.1 200 OK"); 
                client.println("Content-type:text/plain");
                client.println("Connection: close"); 
                client.println(); 
                client.printf("Thresholds set: HIGH=%.2f, LOW=%.2f\n", HIGH_THRESHOLD, LOW_THRESHOLD);
                Serial.printf("✅ Thresholds updated: HIGH=%.2f, LOW=%.2f\n", HIGH_THRESHOLD, LOW_THRESHOLD);
              } else {
                client.println("HTTP/1.1 400 Bad Request"); 
                client.println("Content-type:text/plain");
                client.println("Connection: close"); 
                client.println(); 
                client.println("Error: High threshold must be greater than Low threshold.");
              }
            } else {
              client.println("HTTP/1.1 400 Bad Request"); 
              client.println("Content-type:text/plain");
              client.println("Connection: close"); 
              client.println(); 
              client.println("Error: Missing parameters. Use /setThreshold?high=30&low=24");
            }
          }

          break;
        }
      }
    }
    delay(1);
    client.stop();
  }
}

// ------- Helper Functions --------
void lockDoor() {
  doorServo.write(0); // adjust angle if needed for "locked"
  doorLocked = true;
}
void unlockDoor() {
  doorServo.write(90); // adjust angle if needed for "unlocked"
  doorLocked = false;
}
void setRGB(int r, int g, int b) {
  const int redChannel = 0;
  const int greenChannel = 1;
  const int blueChannel = 2;
  ledcWrite(redChannel, r);
  ledcWrite(greenChannel, g);
  ledcWrite(blueChannel, b);
}
