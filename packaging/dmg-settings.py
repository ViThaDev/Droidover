import os

# dmgbuild receives the signed distribution app and rendered background from
# the caller, so the settings never refer to a user's installed applications.
files = [(defines["app"], "Droidover.app")]
symlinks = {"Applications": "/Applications"}
background = defines["background"]
window_rect = ((100, 100), (900, 560))
default_view = "icon-view"
show_toolbar = False
show_status_bar = False
show_pathbar = False
icon_size = 128
text_size = 16
icon_locations = {"Droidover.app": (270, 350), "Applications": (630, 350)}
format = "UDZO"
filesystem = "HFS+"
