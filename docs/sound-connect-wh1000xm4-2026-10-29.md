# Sound Connect 13.3.0 / WH-1000XM4 — 29 October 2026

Source: `droidover` repository.
Target: unchanged `com.sony.songpal.mdr` 13.3.0 APK and the user's WH-1000XM4,
headset firmware 3.0.1. macOS continues to own audio playback and initial pairing.

## Repairs

- An ordinary Realm fd callback was registered as a Unity vsync receiver and
  invoked by the detached feeder before its owning thread began polling. The
  guest aborted with `Realm accessed from incorrect thread`. Synthetic Unity
  handling now requires its known callback and handler offsets in the same
  loaded `libunity.so`. Ordinary callbacks stay on their owning looper and are
  also polled between busy Java messages. Foreign polls cannot execute ordinary
  callbacks or drain another thread's choreographer callbacks. Removing a native
  fd also removes its Unity feed registration.
- Bluetooth adapter/device/profile queries use IOBluetooth. Paired devices,
  names, class, bond state, cached service UUIDs, SDP queries and A2DP/headset
  connection lists are real host results. macOS sometimes returns a single
  UUID directly for an SDP service-class list; that form is now handled.
- RFCOMM uses SDP-resolved service channels, authentication for secure sockets,
  async open completion, MTU-sized writes, queued reads, remote EOF and explicit
  close cancellation. Bluetooth work has its own runloop: app initialization
  happens before the Cocoa runloop, so synchronous main-queue dispatch deadlocked
  startup in the first integration build. JNI events return through Android
  handlers rather than invoking app callbacks on host delegate threads.
- CoreBluetooth supplies scan advertisements and a GATT client for discovered
  peripherals. Advertisement data is reconstructed from real host fields; the
  Android side parses and filters it. CoreBluetooth hides hardware MAC addresses,
  so BLE handles use persistent local identifiers mapped to host peripheral UUIDs.
- Added modern LE Audio capability queries, reporting unsupported. Host MTU
  negotiation requests, reliable GATT write transactions, Android telephony/profile
  mutation, BLE advertising and server/listen APIs remain unsupported; no synthetic
  success is reported for those operations.
- Sony stores an enabled/disabled text-colour selector in `res/drawable`.
  Complex-colour loading now accepts that folder, and inflation retains the
  selector and the view's theme. Progress indicators read their styled tint and
  use `colorControlActivated`, rather than Sony's surface-valued `colorPrimary`.
- BitmapDrawable and ImageView's bitmap fast path now honor programmatic tint
  and explicit color filters. Sony's dynamically tinted PNG icons had stayed black.
- A Fragment implements LifecycleOwner, but its `fragment_container_view_tag`
  belongs to one root view. The context-wide owner fallback incorrectly returned
  the ShortcutFragment when BigHeaderView searched for its containing SettingsTopFragment.
  The resulting cast exception blocked touch and scroll callbacks. Fragment root
  tags now stay local, while lifecycle-owner tags retain detached-view lookup.

## Evidence and feature status

| Capability | Result |
|---|---|
| Startup / onboarding | Verified rendered welcome and consent screens; original Realm abort gone |
| Paired headset detection | Verified actual WH-1000XM4 in paired and connected A2DP lists |
| Sony control transport | Verified real service UUID, authenticated RFCOMM connection, MTU 667, bidirectional application traffic and clean close/reconnect |
| Status / main screen | Verified headset name, 100% battery, AAC, ANC/ambient/EQ shortcut cards |
| Full settings navigation | User confirmed “All device settings” opens the settings list |
| Physical control effects | User initially reported some controls working, then clarified that the full list was not visible from the shortcut screen; individual settings are not all independently verified |
| Text / icon rendering | Light/dark selector, state transitions, progress tint and bitmap tint pixel checks pass |
| CoreBluetooth scan / GATT | Implemented; no independent end-to-end BLE peripheral acceptance yet; WH-1000XM4 control here uses Classic RFCOMM |
| Sign-in / cloud backup | Sign-in entry rendered; account authentication and backup not verified |
| Adaptive sound / location / activity | Screen available; phone-dependent sensing and real-world automation not verified |
| 360 Reality Audio / camera setup | Not verified end to end |
| Firmware update | Not executed or certified; transport connectivity alone is not update validation |
| Unity | Classifier boundary checks pass; no Unity game corpus available for end-to-end testing |

## Regression checks

`bash debug/sound_connect_checks.sh /path/to/base.apk` checks advertisement parsing,
scan filters, socket API contracts, Sony selectors in both appearances, fragment tag
isolation, bitmap tint and filter pixels across all scale types, rotate drawables,
custom card chrome, window behavior, actual built native looper affinity, Unity
receiver classification, and production native stream behavior including close during read.

Additional checks passed: LG's real appearance selector across repeated night changes,
launcher native/Java failure classification, independent app lifecycle/log handling,
full Java/native build, launcher packaging and self-containment audit.
`BluetoothHostCheck.java` plus its JNI host runs the actual headset discovery,
A2DP/service queries and control-channel connect/close test. It must run without a
competing Sound Connect control session and requires normal macOS device access.

The repository-wide diff check also reports a pre-existing extra EOF blank line in
`runtime/translator/src/bionic_shim_sigchain.cpp`, outside this task's changes.
The focused changed-file whitespace check passes.

## Deployment and rollback

The launcher candidate passed its self-containment audit. The updated canonical
bundle is `/Applications/Mac.apk.app`; installed wrappers use its staged shared runtime.
Build identity: JARS_ID `2a70bd4854d47b20`, NATIVE_ID `aefe7c00de2fd58e`.

Pre-install copies are preserved in
`test-runs/sony-runtime-rollback-2026-10-29/Mac.apk.app` and `.../runtime`.
The diagnostic app used a copied Android root under `test-runs/sony-launch/android`.
Original Sound Connect APKs and application data were not replaced or erased.
Logs, screenshots, copied APKs and account data stay in ignored test directories.

Installed-wrapper verification: the normal `/Applications/Sound-Connect.app`
launched the staged runtime with the expected JARS_ID/NATIVE_ID. Its current run
registered the WH-1000XM4 and rendered 100% battery plus “All device settings”.
The staged executable and both framework/loader jars match the canonical bundle.
No Realm abort or fragment cast exception appears in this installed run.
The normal installed app is left open; the diagnostic instance is closed.
