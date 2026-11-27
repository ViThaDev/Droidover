# Sound Connect dialog colors

Sony's dialog theme explicitly declares android:background; its app-owned message views use that dark color. Mac.apk's fallback window panel independently used colorBackgroundFloating, leaving the transparent AppCompat button bar over a lighter fill. The fallback now prefers a resolvable, explicitly declared dialog theme background and otherwise retains its previous floating-background behavior.

The test app's power confirmation was visually checked: message and button bar share a continuous dark background, and the text and buttons remain legible. SonyDialogBackgroundCheck verifies both light and dark theme values. The focused sound_connect_checks.sh suite, including existing window/dialog, appearance, Bluetooth stream and looper checks, passed.

The installed runtime has not been updated: the earlier explicitly requested delivery conditions remain outstanding, notably Bluetooth-off Connect waiting indefinitely, no-paired-device validation and multipoint scrolling. The correction is in the current experimental runtime build and test app only.
