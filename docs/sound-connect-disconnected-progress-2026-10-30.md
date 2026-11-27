# Sound Connect disconnected-screen progress

A candidate runtime handles ACTION_REQUEST_ENABLE for result by posting RESULT_OK only when the native host reports Bluetooth on and RESULT_CANCELED otherwise. This avoids the prior ActivityNotFoundException. No system Bluetooth setting is modified by this handler.

With macOS Bluetooth off, the test copy displayed Sony's not-connected screen with Connect and Switch devices. Switch devices opened the saved-device list. Connect displayed a connecting spinner that remained until Bluetooth was enabled; this failure is unresolved. Once Bluetooth was enabled and WH-1000XM4 connected, the test app exchanged RFCOMM traffic and displayed the connected-device screen.

The Bluetooth-enable cancellation check and existing focused checks passed; the candidate launcher built and passed its self-containment audit. It has not been installed. Test and user data remain separate. No-paired-device behavior and the multipoint scroll issue are not verified/fixed. Investigate a host Bluetooth settings handoff with accurate result/cancellation and the app's connection timeout before promotion.
