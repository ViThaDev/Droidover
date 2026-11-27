#import <AppKit/AppKit.h>
#import <WebKit/WebKit.h>
#include <cstdio>

// Replay only an anonymous, public HTML/JS download in a disposable store.
// CSP blocks every external resource; navigation delegate denies navigation.
static bool loaded;
@interface OfflineNavigation : NSObject<WKNavigationDelegate>
@property BOOL allowedInitialDocument;
@end
@implementation OfflineNavigation
- (void)webView:(WKWebView*)view didFinishNavigation:(WKNavigation*)navigation { loaded = true; }
- (void)webView:(WKWebView*)view decidePolicyForNavigationAction:(WKNavigationAction*)action
        decisionHandler:(void (^)(WKNavigationActionPolicy))decide {
    // loadHTMLString's initial navigation uses the supplied base URL but is
    // backed by the in-memory HTML, not an HTTP fetch.
    if(!self.allowedInitialDocument && action.targetFrame.isMainFrame){
        self.allowedInitialDocument=YES;decide(WKNavigationActionPolicyAllow);return;
    }
    decide(WKNavigationActionPolicyCancel);
}
@end
static void Pump(double delay = 0.02) {
    [[NSRunLoop mainRunLoop] runUntilDate:[NSDate dateWithTimeIntervalSinceNow:delay]];
}
static NSString* const observe = @"(function(){window.__fixtureErrors=[];"
    "function save(e){var m=String(e&&e.message||'');"
    "var category=m.indexOf('TrustedTypePolicyOptions')>=0?'policy_callback':m.indexOf('null is not an object')>=0?'null_object':'other';"
    "if(__fixtureErrors.length<20)__fixtureErrors.push({type:String(e&&e.name||'Error'),category:category});}"
    "window.addEventListener('error',function(e){save(e.error)});"
    "window.addEventListener('unhandledrejection',function(e){save(e.reason)});"
    "var original=console.error;console.error=function(){for(var e of arguments)if(e&&typeof e.message==='string')save(e);return Reflect.apply(original,this,arguments)};})();";
static NSString* const checkGuard = @"window.__fixtureGuard={};try{"
    "var p=trustedTypes.createPolicy('macapk-negative-check',{});"
    "try{p.createScriptURL('fixture');__fixtureGuard.missingRejected=false}"
    "catch(e){__fixtureGuard.missingRejected=e instanceof TypeError}}"
    "catch(e){__fixtureGuard.unavailable=true}";
static NSString* const retainCallbacks = @"(function(){var factory=window.trustedTypes;"
    "if(!factory||typeof factory.createPolicy!=='function')return;"
    "var kept=new WeakMap;var create=factory.createPolicy;"
    "var replacement=new Proxy(create,{apply:function(target,receiver,args){"
    "if(!args[1]||(typeof args[1]!=='object'&&typeof args[1]!=='function'))return Reflect.apply(target,receiver,args);"
    "var callbacks=[],options=args[1];var observed=new Proxy(options,{get:function(obj,key){"
    "var value=Reflect.get(obj,key,obj);if(typeof value==='function')callbacks.push(value);return value}});"
    "var forwarded=Array.from(args);forwarded[1]=observed;var policy=Reflect.apply(target,receiver,forwarded);"
    "kept.set(policy,callbacks);return policy}});"
    "Object.defineProperty(factory,'createPolicy',{value:replacement,writable:true,configurable:true});})();";

static bool Run(NSString* html,NSString* js,bool retain) {
    loaded = false;
    WKWebViewConfiguration* config = [WKWebViewConfiguration new];
    config.websiteDataStore = WKWebsiteDataStore.nonPersistentDataStore;
    for (NSString* source in retain ? @[observe,retainCallbacks,checkGuard] : @[observe,checkGuard])
        [config.userContentController addUserScript:[[WKUserScript alloc] initWithSource:source
            injectionTime:WKUserScriptInjectionTimeAtDocumentStart forMainFrameOnly:YES]];
    [config.userContentController addUserScript:[[WKUserScript alloc] initWithSource:js
        injectionTime:WKUserScriptInjectionTimeAtDocumentEnd forMainFrameOnly:YES]];
    WKWebView* page = [[WKWebView alloc] initWithFrame:NSMakeRect(0,0,600,400) configuration:config];
    OfflineNavigation* navigation = [OfflineNavigation new];page.navigationDelegate = navigation;
    NSWindow* window = [[NSWindow alloc] initWithContentRect:page.frame
        styleMask:NSWindowStyleMaskTitled backing:NSBackingStoreBuffered defer:NO];
    window.title = @"Messages offline startup check";window.contentView = page;[window orderFront:nil];
    [page loadHTMLString:html baseURL:[NSURL URLWithString:@"https://messages.google.com/web/satelliteLoader"]];
    NSDate* deadline = [NSDate dateWithTimeIntervalSinceNow:15];
    while(!loaded && deadline.timeIntervalSinceNow>0)Pump();
    if(!loaded){std::puts("Offline fixture failed to load");[window orderOut:nil];return false;}
    for(int i=0;i<50;i++)Pump();
    __block bool done=false;
    NSString* query=[NSString stringWithFormat:@"JSON.stringify({mode:'%@',ready:document.readyState,guard:window.__fixtureGuard,errors:window.__fixtureErrors||[]})",retain?@"retain":@"baseline"];
    [page evaluateJavaScript:query completionHandler:^(id value,NSError* error){
        if([value isKindOfClass:NSString.class])std::puts([value UTF8String]);
        else std::puts("Offline fixture did not return a report");done=true;
    }];
    deadline=[NSDate dateWithTimeIntervalSinceNow:5];while(!done&&deadline.timeIntervalSinceNow>0)Pump();
    [page stopLoading];[window orderOut:nil];return done;
}
int main(int argc,char** argv){@autoreleasepool{
    if(argc!=3)return 2;
    NSString* html=[NSString stringWithContentsOfFile:@(argv[1]) encoding:NSUTF8StringEncoding error:nil];
    NSString* js=[NSString stringWithContentsOfFile:@(argv[2]) encoding:NSUTF8StringEncoding error:nil];
    if(!html.length||!js.length)return 2;
    // Remove connection hints as well as blocking fetchable resources by CSP.
    NSRegularExpression* hints=[NSRegularExpression regularExpressionWithPattern:@"<link\\b[^>]*rel=[\"'](?:preconnect|dns-prefetch|prefetch|prerender)[\"'][^>]*>" options:NSRegularExpressionCaseInsensitive error:nil];
    html=[hints stringByReplacingMatchesInString:html options:0 range:NSMakeRange(0,html.length) withTemplate:@""];
    NSString* csp=@"<meta http-equiv=\"Content-Security-Policy\" content=\"default-src 'none';script-src 'unsafe-inline';style-src 'unsafe-inline';require-trusted-types-for 'script'\">";
    NSRange head=[html rangeOfString:@"<head>" options:NSCaseInsensitiveSearch];
    if(head.location==NSNotFound)return 2;
    html=[html stringByReplacingCharactersInRange:NSMakeRange(NSMaxRange(head),0) withString:csp];
    [NSApplication sharedApplication];
    bool first=Run(html,js,false);bool second=Run(html,js,true);
    return first&&second?0:1;
}}
