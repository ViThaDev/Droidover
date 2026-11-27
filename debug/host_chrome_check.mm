#include "macapk/host_chrome.h"
#include <cstdio>
#include <thread>
int main(int argc, char** argv) {
    if (argc != 2) return 2;
    if (!macapk::HostChromeVerifiedPath("/nonexistent/Chrome.app").empty()) return 3;
    if (!macapk::HostChromeVerifiedPath(argv[1]).empty()) return 4;
    if (macapk::HostChromeCallbackStatus("/Applications/LG-ThinQ.app", "com.lge.lgthinq") != 1) return 7;
    if (macapk::HostChromeCallbackStatus(argv[1], "com.lge.lgthinq") != -33) return 8;
    if (macapk::HostChromeCallbackStatus("/Applications/LG-ThinQ.app", "another.scheme") != -32) return 9;
    if (macapk::HostChromeVerifiedPath().empty()) { puts("No verified Chrome in this execution environment"); return 5; }
    int status = 0;
    std::thread worker([&] { status = macapk::HostChromeOpen("https://example.invalid/authorize", "/nonexistent/Chrome.app", argv[1], "com.lge.lgthinq"); });
    worker.join();
    if (status != -2) return 6;
    puts("PASS: verified Google Chrome; missing/other-signer browsers rejected; launch rejects untrusted path");
}
