#import <AppKit/AppKit.h>
#import <WebKit/WebKit.h>
#include "webview_mouse_touch.h"
#include <cstdio>
#include <cstdlib>

static void Check(bool ok, const char* message) {
    if (!ok) { std::fprintf(stderr,"FAIL: %s\n",message); std::exit(1); }
}
static void Pump(double seconds = 0.08) {
    [[NSRunLoop mainRunLoop] runUntilDate:[NSDate dateWithTimeIntervalSinceNow:seconds]];
    [NSApp updateWindows];
}
static id JS(WKWebView* view, NSString* source) {
    __block bool done=false; __block id value=nil; __block NSError* failure=nil;
    [view evaluateJavaScript:source completionHandler:^(id result,NSError* error){ value=result;failure=error;done=true; }];
    NSDate* end=[NSDate dateWithTimeIntervalSinceNow:10];
    while(!done&&end.timeIntervalSinceNow>0)Pump(0.01);
    if(failure)std::fprintf(stderr,"%s\n",failure.localizedDescription.UTF8String);
    Check(done&&!failure,"WebKit evaluation");return value;
}
static void Pointer(WKWebView* view, NSString* phase, NSString* target, int x, int y, int buttons=1) {
    JS(view,[NSString stringWithFormat:@"input('%@','%@',%d,%d,%d)",phase,target,x,y,buttons]);
}
static void Tap(WKWebView* view, NSString* target, int x, int y) {
    Pointer(view,@"down",target,x,y);Pointer(view,@"up",target,x,y,0);
    JS(view,[NSString stringWithFormat:@"compatClick('%@')",target]);
}
static NSString* const html=@"<style>html,body{margin:0;height:800px;background:white;color:black}"
"@media(prefers-color-scheme:dark){body{background:rgb(20,20,20);color:white}}"
"#chart{position:absolute;left:20px;top:20px;width:200px;height:100px;background:gray;touch-action:none;user-select:none}"
"button{position:absolute;left:260px;width:150px;height:50px}#normal{top:20px}#once{top:100px}</style>"
"<div id=chart>Chart</div><button id=normal>Normal</button><button id=once>Touch button</button><span id=fixed style='color:rgb(255,0,0)'>Fixed</span>"
"<script>window.ready=1;window.s={start:0,move:0,end:0,cancel:0,click:0,command:0,buttonClick:0,keys:0,right:0,media:0};"
"var c=document.getElementById('chart');"
"c.addEventListener('touchstart',function(e){s.start++;s.id=e.changedTouches[0].identifier;s.x=e.changedTouches.item(0).clientX;s.target=e.target.id;s.touchTrusted=e.isTrusted;});"
"c.addEventListener('touchmove',function(e){s.move++;s.same=e.changedTouches[0].identifier===s.id;e.preventDefault();},{passive:false});"
"c.addEventListener('touchend',function(e){s.end++;s.ended=e.touches.length===0;s.lastX=e.changedTouches[0].clientX;});"
"c.addEventListener('touchcancel',function(){s.cancel++;});"
"normal.addEventListener('click',function(){s.click++;});"
"once.addEventListener('touchstart',function(e){e.preventDefault();},{passive:false});"
"once.addEventListener('touchend',function(){s.command++;});once.addEventListener('click',function(){s.buttonClick++;});"
"window.addEventListener('keydown',function(){s.keys++;});"
"c.addEventListener('contextmenu',function(e){s.right++;e.preventDefault();});"
"window.input=function(phase,id,x,y,buttons){var target=document.getElementById(id)||document.body;var e={target:target,clientX:x,clientY:y,pageX:x,pageY:y,screenX:x,screenY:y,pointerId:1,button:0,buttons:buttons,cancelable:true,detail:1,preventDefault:function(){this.prevented=true},stopImmediatePropagation:function(){}};inputHarness[phase](e)};"
"window.compatClick=function(id){var target=document.getElementById(id),e={target:target,button:0,detail:1,preventDefault:function(){},stopImmediatePropagation:function(){}};if(inputHarness.click(e))target.dispatchEvent(new MouseEvent('click',{bubbles:true,button:0,detail:1}));};"
"window.matchMedia('(prefers-color-scheme:dark)').addEventListener('change',function(){s.media++;});</script>";
static void Load(WKWebView* view) {
    [view loadHTMLString:html baseURL:nil];Pump(0.4);
    NSDate* deadline=[NSDate dateWithTimeIntervalSinceNow:10];
    while(deadline.timeIntervalSinceNow>0) {
        if([JS(view,@"window.ready===1") boolValue])return;Pump();
    }Check(false,"Fixture loaded");
}
static void RunChecks(){@autoreleasepool{
    WKWebViewConfiguration* config=[WKWebViewConfiguration new];
    config.websiteDataStore=WKWebsiteDataStore.nonPersistentDataStore;
    [config.userContentController addUserScript:[[WKUserScript alloc] initWithSource:[@"window.inputHarness=" stringByAppendingString:@(MacapkMouseTouchScript())]
        injectionTime:WKUserScriptInjectionTimeAtDocumentStart forMainFrameOnly:NO]];
    NSWindow* window=[[NSWindow alloc] initWithContentRect:NSMakeRect(50,50,600,400)
        styleMask:NSWindowStyleMaskTitled backing:NSBackingStoreBuffered defer:NO];
    window.title=@"Mac.apk local input check";
    WKWebView* view=[[WKWebView alloc] initWithFrame:NSMakeRect(0,0,600,400) configuration:config];
    window.contentView=view;[window makeKeyAndOrderFront:nil];[NSApp activate];[window makeFirstResponder:view];Load(view);
    Tap(view,@"chart",60,50);
    Check([JS(view,@"s.start===1&&s.end===1&&s.target==='chart'&&s.x===60&&s.ended&&s.touchTrusted===false") boolValue],"Production adapter dispatches one untrusted touch tap with CSS coordinates");
    Pointer(view,@"down",@"chart",70,55);Pointer(view,@"move",@"chart",160,60);
    Pointer(view,@"up",@"outside",550,280,0);
    Check([JS(view,@"s.move>0&&s.same&&s.end===2&&s.lastX===550") boolValue],"Drag/release outside preserves target and identifier");
    Tap(view,@"normal",300,40);Check([JS(view,@"s.click===1") boolValue],"Normal button activates once");
    Tap(view,@"once",300,120);Check([JS(view,@"s.command===1&&s.buttonClick===0") boolValue],"Consumed touch suppresses duplicate native click");
    Pointer(view,@"down",@"chart",60,50);JS(view,@"window.dispatchEvent(new Event('blur'))");
    Pointer(view,@"up",@"chart",60,50,0);
    Check([JS(view,@"s.cancel===1&&s.end===2") boolValue],"Cancellation ends touch without touchend");
    JS(view,@"var before=s.start;chart.dispatchEvent(new PointerEvent('pointerdown',{pointerType:'mouse',isPrimary:true,button:0,bubbles:true}));window.fakeIgnored=s.start===before");
    Check([JS(view,@"fakeIgnored") boolValue],"Synthetic source events are not promoted to real input");
    JS(view,@"normal.dispatchEvent(new KeyboardEvent('keydown',{bubbles:true,key:'Enter'}));window.keyboardClickAllowed=inputHarness.click({target:once,button:0,detail:0});window.wheelCount=0;normal.addEventListener('wheel',function(){wheelCount++});normal.dispatchEvent(new WheelEvent('wheel',{bubbles:true,deltaY:80}));");
    Check([JS(view,@"s.keys===1&&keyboardClickAllowed&&wheelCount===1") boolValue],"Keyboard activation and wheel events are unchanged");
    JS(view,@"chart.dispatchEvent(new PointerEvent('pointerdown',{pointerType:'mouse',button:2,bubbles:true}));chart.dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,button:2}));");
    Check([JS(view,@"s.right===1&&s.start===3") boolValue],"Secondary click stays a mouse event");
    view.appearance=[NSAppearance appearanceNamed:NSAppearanceNameDarkAqua];Pump(0.3);
    Check([JS(view,@"matchMedia('(prefers-color-scheme:dark)').matches&&getComputedStyle(document.body).backgroundColor==='rgb(20, 20, 20)'&&getComputedStyle(fixed).color==='rgb(255, 0, 0)'") boolValue],"Dark appearance selects authored colors without inversion");
    view.appearance=[NSAppearance appearanceNamed:NSAppearanceNameAqua];Pump(0.3);
    Check([JS(view,@"!matchMedia('(prefers-color-scheme:dark)').matches&&getComputedStyle(document.body).backgroundColor==='rgb(255, 255, 255)'&&s.media>=1") boolValue],"Live light appearance and media-query notification");
    Load(view);Tap(view,@"chart",65,55);
    Check([JS(view,@"s.start===1&&s.end===1") boolValue],"Navigation installs a clean adapter");
    [window orderOut:nil];
    std::puts("PASS: production adapter in real WebKit, gesture state/coordinates, cancellation, single activation, input trust guard and authored appearance");
}}
int main(){@autoreleasepool{
    [NSApplication sharedApplication];[NSApp setActivationPolicy:NSApplicationActivationPolicyRegular];
    [NSTimer scheduledTimerWithTimeInterval:0.1 repeats:NO block:^(NSTimer*){RunChecks();[NSApp stop:nil];}];
    [NSApp run];
}}
