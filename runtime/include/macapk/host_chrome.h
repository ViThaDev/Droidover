#pragma once
#include <string>
namespace macapk {
// An explicit path is used only by the native regression check. Production
// resolves Chrome from LaunchServices and verifies its Google signing identity.
std::string HostChromeVerifiedPath(const char* path = nullptr);
int HostChromeCallbackStatus(const char* bundlePath, const char* scheme);
int HostChromeOpen(const char* url, const char* chromePath, const char* bundlePath,
                   const char* scheme);
bool HostChromeAppActive();
}
