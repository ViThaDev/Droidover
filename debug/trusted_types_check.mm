#import <AppKit/AppKit.h>
#import <WebKit/WebKit.h>
#include <cstdio>

// Synthetic page only. No network, account data or persistent browser store.
static WKWebView* page;
static bool loaded;
@interface FixtureNavigation : NSObject<WKNavigationDelegate>
@end
@implementation FixtureNavigation
- (void)webView:(WKWebView*)view didFinishNavigation:(WKNavigation*)navigation { loaded = true; }
@end
static void Pump() {
    [[NSRunLoop mainRunLoop] runUntilDate:[NSDate dateWithTimeIntervalSinceNow:0.02]];
}
static bool Probe(NSString* phase) {
    __block bool done = false; __block bool passed = false;
    NSString* script = [@"(function(){var out={phase:'PHASE',available:!!window.trustedTypes,visibility:document.visibilityState};if(!out.available)return JSON.stringify(out);"
        "var identity=function(s){return s};var p=trustedTypes.createPolicy('macapk-fixture-PHASE',"
        "{createHTML:identity,createScript:identity,createScriptURL:identity});"
        "for(var k of ['createHTML','createScript','createScriptURL']){try{out[k]=String(p[k]('fixture'))==='fixture'?'ok':'wrong'}"
        "catch(e){out[k]=e.name+': '+e.message}}"
        "var restricted=trustedTypes.createPolicy('macapk-restricted-PHASE',{createHTML:identity});"
        "try{restricted.createScriptURL('fixture');out.restricted='allowed'}catch(e){out.restricted=e.name}"
        "return JSON.stringify(out)})()" stringByReplacingOccurrencesOfString:@"PHASE" withString:phase];
    [page evaluateJavaScript:script completionHandler:^(id value,NSError* error) {
        if (error) std::fprintf(stderr,"WebKit error: %s\n",error.localizedDescription.UTF8String);
        else {
            std::puts([value UTF8String]);
            NSData* data = [value dataUsingEncoding:NSUTF8StringEncoding];
            NSDictionary* result = [NSJSONSerialization JSONObjectWithData:data options:0 error:nil];
            passed = [result[@"createHTML"] isEqual:@"ok"] && [result[@"createScript"] isEqual:@"ok"]
                && [result[@"createScriptURL"] isEqual:@"ok"] && [result[@"restricted"] isEqual:@"TypeError"];
        }
        done = true;
    }];
    NSDate* deadline = [NSDate dateWithTimeIntervalSinceNow:8];
    while (!done && deadline.timeIntervalSinceNow > 0) Pump();
    if (!done) std::fprintf(stderr,"Timed out awaiting synthetic WebKit evaluation\n");
    return done && passed;
}
int main() { @autoreleasepool {
    [NSApplication sharedApplication];
    WKWebViewConfiguration* config = [WKWebViewConfiguration new];
    config.websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore;
    page = [[WKWebView alloc] initWithFrame:NSMakeRect(0,0,600,400) configuration:config];
    FixtureNavigation* navigation = [FixtureNavigation new];
    page.navigationDelegate = navigation;
    NSWindow* window = [[NSWindow alloc] initWithContentRect:NSMakeRect(80,80,600,400)
        styleMask:NSWindowStyleMaskTitled backing:NSBackingStoreBuffered defer:NO];
    window.title = @"Mac.apk local web compatibility check";
    NSView* host = [[NSView alloc] initWithFrame:page.frame];
    [host addSubview:page]; window.contentView = host; [window orderFront:nil];
    [page loadHTMLString:@"<!doctype html><title>Synthetic compatibility check</title><p>Local test</p>"
        baseURL:[NSURL URLWithString:@"https://messages.google.com/web/satelliteLoader"]];
    NSDate* deadline = [NSDate dateWithTimeIntervalSinceNow:15];
    while (!loaded && deadline.timeIntervalSinceNow > 0) Pump();
    if (!loaded) { std::fprintf(stderr,"Timed out loading local fixture\n"); return 1; }
    bool passed = Probe(@"visible");
    page.hidden = YES; Pump();
    passed = Probe(@"hidden") && passed;
    page.hidden = NO; [page removeFromSuperview]; Pump();
    passed = Probe(@"detached") && passed;
    [host addSubview:page]; Pump();
    passed = Probe(@"restored") && passed;
    [window orderOut:nil];
    return passed ? 0 : 1;
} }
