# Sound Connect layout investigation — 30 October 2026

Delivery is incomplete. The installed shared runtime has not been promoted during this investigation.

## Confirmed corrections in source

- View.animate() retains its animator; cancellation stops the actual pending/running animation. Independent property batches and one-shot actions do not leak across recycled rows.
- LinearLayout reads XML divider/showDividers/dividerPadding attributes. Sony's unchanged fragment_shortcut resource requests a transparent 12-pixel divider. The user confirmed that cards now have gaps in the test app.

## Validation

The focused sound_connect_checks.sh suite passed, including appearance, dialogs/window behavior, animation cancellation, XML shortcut spacing, Bluetooth streams, looper ownership and Unity callback classification. The bundled Sony RecyclerView insertion/removal fixture also passed. Full-settings expansion/collapse improved visibly with the animator correction.

## Unresolved multipoint scrolling

The Compose content layer moves from y=0 to y=-110 during dragging, then returns to zero. Captured reset stacks include both AndroidComposeView.onLayout and its dispatchDraw-driven placement pass, through foundation scroll placement and GraphicsLayerOwnerLayer. Thus suppressing periodic heartbeat layout alone was insufficient. That experiment is not enabled by default in current source.

An experiment adding measurement caching, conditional layout and preservation of requests during layout introduced blank startup rendering and was removed. Do not promote that experiment. debug/DynamicLayoutCheck.java records the missing stable-layout/pending-request contract and is not yet part of the passing suite.

Evidence: ignored test-runs/sony-launch/scroll-before-trace.log and scroll-reset-stack.log; diagnostics also in bundle-test.log. The test wrapper uses copied app data under test-runs/sony-launch/android. The original APK/data and existing rollback runtime remain untouched.

Next: isolate scroll-state/max-range values in the actual Compose placement passes, distinguish stale snapshot reads from transient constraints, and reproduce with a minimal bundled-Compose fixture before changing the shared measurement contract. Verify actual multipoint bottom-toggle access and stable scrolling before packaging/installing or reporting completion.
