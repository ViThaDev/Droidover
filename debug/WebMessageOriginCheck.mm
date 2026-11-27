#import "../runtime/src/webview_message_origin.h"
#include <cassert>

int main() {
    @autoreleasepool {
        NSString* origin = WvPortOrigin([NSURL URLWithString:@"https://EXAMPLE.com/path"]);
        assert([origin isEqualToString:@"https://example.com:443"]);
        assert(WvPortSourceAllowed(origin, [NSURL URLWithString:@"https://example.com:443/other"], true));
        assert(!WvPortSourceAllowed(origin, [NSURL URLWithString:@"https://example.com/"], false));
        assert(!WvPortSourceAllowed(origin, [NSURL URLWithString:@"http://example.com/"], true));
        assert(!WvPortSourceAllowed(origin, [NSURL URLWithString:@"https://example.com:444/"], true));
        assert(!WvPortSourceAllowed(origin, [NSURL URLWithString:@"https://example.com.evil.invalid/"], true));
        assert(!WvPortSourceAllowed(origin, [NSURL URLWithString:@"https://example.com@evil.invalid/"], true));
        assert(!WvPortSourceAllowed(nil, [NSURL URLWithString:@"https://example.com/"], true));
        assert(!WvPortSourceAllowed(origin, [NSURL URLWithString:@"file:///tmp/page.html"], true));
        assert(WvPortOrigin([NSURL URLWithString:@"data:text/html,test"]) == nil);
        puts("PASS: message-port origins, default ports, main-frame scope and rejection cases");
    }
}
