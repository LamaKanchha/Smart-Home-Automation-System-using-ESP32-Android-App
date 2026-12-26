# ESP32 smart home with Android control

An Android dashboard reads temperature, humidity and water status from an ESP32 over local Wi-Fi. It can switch a light and fan, and move a model door latch. Physical buttons, a 16×2 LCD and an RFID reader provide controls and feedback at the device.

**Prototype only.** The ESP32 accepts unauthenticated HTTP commands, including door unlock. Use an isolated test network and a demonstration latch. Keep the device off the public internet and away from real access control.

## Project files

- [ESP32 sketch](firmware/SmartHome/SmartHome.ino) handles sensors, the LCD, RFID, servo, buttons and HTTP requests.
- [Android Studio project](android) includes the Java dashboard, background monitoring service, layouts and Gradle wrapper.
- [Local configuration template](firmware/SmartHome/secrets.example.h) contains placeholders for Wi-Fi and optional RFID cards.

## Run the prototype

1. Open the SmartHome sketch in Arduino IDE. Select the matching ESP32 board. The original PWM calls use the Arduino-ESP32 2.x API. Install compatible versions of DHT sensor library, Adafruit Unified Sensor, MFRC522, ESP32Servo and LiquidCrystal_I2C.
2. Copy `secrets.example.h` to `secrets.h` beside the sketch and enter the Wi-Fi details in the copy. RFID access defaults to disabled. To enable it, define AUTHORIZED_CARDS with your own four-byte UIDs in that private header.
3. Upload the firmware and open Serial Monitor at 115200 baud. Note the address assigned by DHCP. With the phone on the same network, check `http://<device-ip>/temperature` for a JSON response.
4. Open **android/** in Android Studio with JDK 17 and Android SDK 35. Replace the example address `192.0.2.10` in [MainActivity.java](android/app/src/main/java/com/example/smarthomeapp/MainActivity.java) and [network_security_config.xml](android/app/src/main/res/xml/network_security_config.xml). The monitoring service shares the dashboard address. Keep local changes out of public commits.
5. Sync Gradle and run on Android 7.0 or later. For a command-line debug build, run `gradlew.bat assembleDebug` on Windows or `sh gradlew assembleDebug` on macOS/Linux from **android/**.

## GPIO map

| Component | ESP32 GPIO |
| --- | --- |
| DHT11 / digital water sensor | 15 / 27 |
| Fan control / LED | 25 / 26 |
| Fan button / LED button | 32 / 33 |
| LCD SDA / SCL | 21 / 22 (address 0x27) |
| RC522 SS / RST / MOSI / MISO / SCK | 5 / 4 / 23 / 19 / 18 |
| RGB red / green / blue | 2 / 16 / 17 |
| Door servo signal | 13 |

The table lists signal connections only. The fan and servo require suitable power and driver circuitry.

## Local HTTP interface

| GET request | Function |
| --- | --- |
| `/temperature` | JSON with temp, humidity and fanState |
| `/waterstatus` | 1 for detected, 0 otherwise |
| `/doorstatus` | locked or unlocked |
| `/led?state=on`, `/led?state=off` | Switch the LED |
| `/fan?state=on`, `/fan?state=off` | Switch the fan |
| `/door?state=lock`, `/door?state=unlock` | Move the model latch |
| `/setThreshold?high=30&low=20` | Set the upper and lower limits in °C |

## Known limitations

The dashboard polls every three seconds. The original app registers two listeners for the threshold button. The last one updates the app alone, so use the HTTP endpoint to update the ESP32. The firmware defaults to 30 °C and 20 °C. Test notifications and actuator behavior on the actual hardware before relying on them.

This public copy uses DHCP and placeholder configuration. Wi-Fi credentials, actual RFID identifiers, build outputs and machine-specific files are excluded.
