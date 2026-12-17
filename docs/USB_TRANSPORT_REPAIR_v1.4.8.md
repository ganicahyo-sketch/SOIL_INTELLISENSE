# USB transport repair v1.4.8

## Diagnosis

The previous launcher used `usb-serial-for-android` and forced the CH34x class onto all four product IDs. Upstream `Ch34xSerialDriver` maps only VID `0x1A86` product IDs `0x7523` and `0x5523`, so `0x5512` and `0xE010` were not guaranteed to work through that class. The class also selects the last USB interface, which is not safe for a multi-interface variant.

## Implemented transport

`WchCh34xUsbSession` now:

- scans all interfaces and requires the same vendor serial interface `FF/01/02` selected by the driver embedded in the vendor APK, then requires its matching bulk IN/OUT endpoints;
- claims that actual interface;
- applies WCH CH34x control initialization (`0x5F`, `0xA1`, `0x9A`, `0x95`, `0xA4`) and 9600 8-N-1 / no flow control;
- uses `UsbDeviceConnection.bulkTransfer` directly to transmit the 48-byte request and receive up to 128 bytes at a time, matching the buffer size used by the vendor app's serial read thread.

## Wire protocol

No Modbus registers are used. The 48-byte poll packet and 19-byte response are proprietary commands/payloads derived from the vendor APK. The application status now reports TX and RX independently. A port-open state never pretends to mean that sensor data were received.

## Recovery

The 19-byte stream accumulator shifts one byte at a time if a candidate packet does not satisfy the moisture/temperature physical alignment checks. It does not assume a response magic header because the vendor parser does not check one.

## Diagnostics on the Sensor / Measure screens

- VID/PID, interface class/subclass/protocol, IN/OUT endpoint addresses
- TX packet count and byte count
- RX read count and byte count
- last RX hex packet
- valid frames, buffered bytes and dropped bytes
- last initialization/transport error

## Validation limits

Static preflight, protocol parsing, agronomy, and calibration tests pass. A physical device is required to confirm the meter's actual VID/PID, response RX, and decoded values. The source was not compiled into APK in this environment.

## Additional recovery and automated tests

The first USB permission request is time-limited to 30 seconds and reports a retryable error if Android does not return its permission result. Cold-start discovery retries several times to cover OTG adapters that enumerate after Activity startup. The build workflow also runs a host-side WCH transport simulation that verifies exact vendor-interface selection, control initialization, TX/RX bulk transfer, clean release, and missing-endpoint failures. This simulation is not a substitute for testing the real meter.
