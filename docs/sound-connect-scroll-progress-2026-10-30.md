# Sound Connect multipoint scrolling

The multipoint page reset because RelativeLayout initially measured its match-parent content against the whole window before measuring it between the toolbar and bottom navigation. Compose used the temporary larger viewport to reduce its scroll range and clamp the current position. The subsequent correct measurement could not restore the lost position.

RelativeLayout now skips that provisional measurement when the vertical bounds are determined by independent, valid above and below anchors. The normal rule solver measures the child using those bounds. The check conservatively falls back to the existing path for missing, dependent, or cyclic anchors.

The focused scroll-range regression passes, including preservation across repeated measurement and clamping when the window actually grows. The Sound Connect test app retained its position after dragging, as confirmed by the user. Dialog, shortcut-spacing, Bluetooth API and streams, looper, Unity classification, window, and RecyclerView checks also passed. The APK and existing app data were not modified.

The final candidate uses the original converted application classes. Further visual checks of that final build and its bottom-toggle click target were blocked by macOS ScreenCaptureKit capture failure. Trackpad scrolling, resizing, and reopening were not fully verified on the final candidate. The separate disconnected-screen work still has an unresolved Bluetooth-off Connect spinner and no-paired-device scenario; the user requested those checks pass before installing that candidate.
