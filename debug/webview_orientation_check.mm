#import <AppKit/AppKit.h>
#import <WebKit/WebKit.h>
#include "webview_orientation.h"
#include <cstdio>
#include <cstdlib>

static void Check(bool ok, const char* message) {
    if (!ok) { std::fprintf(stderr, "FAIL: %s\n", message); std::exit(1); }
}
static id Evaluate(WKWebView* view, NSString* script) {
    __block bool done = false;
    __block id value = nil;
    __block NSError* failure = nil;
    [view evaluateJavaScript:script completionHandler:^(id result, NSError* error) {
        value = result; failure = error; done = true;
    }];
    NSDate* deadline = [NSDate dateWithTimeIntervalSinceNow:10];
    while (!done && deadline.timeIntervalSinceNow > 0)
        [[NSRunLoop mainRunLoop] runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.01]];
    if (failure) std::fprintf(stderr, "%s\n", failure.localizedDescription.UTF8String);
    Check(done && !failure, "WebKit evaluation completes");
    return value;
}

int main() { @autoreleasepool {
    [NSApplication sharedApplication];
    auto configuration = [WKWebViewConfiguration new];
    configuration.websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore;
    [configuration.userContentController addUserScript:[[WKUserScript alloc]
        initWithSource:@"window.nativeOrientation=screen.orientation;window.nativeLock=screen.orientation.lock;"
        injectionTime:WKUserScriptInjectionTimeAtDocumentStart forMainFrameOnly:NO]];
    NSString* initial = @(MacapkGuestOrientationScript(896, 1832).c_str());
    [configuration.userContentController addUserScript:[[WKUserScript alloc]
        initWithSource:initial injectionTime:WKUserScriptInjectionTimeAtDocumentStart forMainFrameOnly:NO]];
    WKWebView* view = [[WKWebView alloc] initWithFrame:NSMakeRect(0, 0, 448, 916) configuration:configuration];
    [view loadHTMLString:@"<script>window.initialType=screen.orientation.type;window.changes=0;window.legacyChanges=0;screen.orientation.onchange=function(){changes++};window.addEventListener('orientationchange',function(){legacyChanges++});</script>" baseURL:nil];
    NSDate* deadline = [NSDate dateWithTimeIntervalSinceNow:15];
    bool loaded = false;
    while (deadline.timeIntervalSinceNow > 0) {
        [[NSRunLoop mainRunLoop] runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.02]];
        if ([Evaluate(view, @"typeof initialType !== 'undefined'") boolValue]) { loaded = true; break; }
    }
    Check(loaded, "Document start precedes app scripts");
    Check([Evaluate(view, @"initialType==='portrait-primary' && screen.orientation.type==='portrait-primary' && screen.orientation.angle===0 && window.orientation===0") boolValue], "Portrait guest overrides landscape Mac monitor");
    Check([Evaluate(view, @"screen.orientation===nativeOrientation && screen.orientation instanceof ScreenOrientation && screen.orientation.lock===nativeLock") boolValue], "Native orientation object and APIs preserved");
    Evaluate(view, @(MacapkGuestOrientationScript(1832, 896).c_str()));
    Check([Evaluate(view, @"screen.orientation.type==='landscape-primary' && screen.orientation.angle===90 && window.orientation===90 && changes===1 && legacyChanges===1") boolValue], "Guest rotation sends modern and legacy notifications");
    Evaluate(view, @(MacapkGuestOrientationScript(1920, 900).c_str()));
    Evaluate(view, @(MacapkGuestOrientationScript(1, 1).c_str()));
    Check([Evaluate(view, @"changes===1 && screen.orientation.angle===90") boolValue], "Same orientation and hide sentinel do not notify or reset");
    Evaluate(view, @(MacapkGuestOrientationScript(896, 1832).c_str()));
    Check([Evaluate(view, @"screen.orientation.type==='portrait-primary' && changes===2 && legacyChanges===2") boolValue], "Return to portrait");
    std::puts("PASS: production orientation script in real WebKit, document start, native APIs, guest rotation, events and hide sentinel");
} }
