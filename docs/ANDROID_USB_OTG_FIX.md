# Soil-IntelliSense Android v1.4.3 — USB Soil Meter 8-in-1

See [`SOIL_METER_8IN1_USB_PROTOCOL.md`](SOIL_METER_8IN1_USB_PROTOCOL.md) for the reverse-engineered vendor protocol and caveats.

The native app detects the supported CH340/CH341 USB identifiers from `Soil_Detector_1.0.2-2` (VID 0x1A86; PIDs 0x7523, 0x5523, 0x5512, 0xE010), advertises itself as a USB attachment handler, requests Android permission, and opens the CH34x serial driver.

The app uses the vendor's 9600 baud default and the 8-N-1 implementation setting. It sends the vendor's 48-byte poll command once per second and reads 19-byte response payloads using the exact byte offsets and scaling recovered from the APK. Saved two-point calibration is applied before local persistence; an invalid pH (outside 0–14) is not stored. Raw response HEX is retained for diagnostics.

Do not treat static reverse engineering as physical-device validation. Verify the real device VID/PID, serial-line configuration, response length, endpoint behavior, and value ranges with the meter attached to an Android phone over OTG.
