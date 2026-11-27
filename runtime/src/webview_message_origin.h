#pragma once
#import <Foundation/Foundation.h>

static inline NSString* WvPortOrigin(NSURL* url) {
    NSString* scheme = url.scheme.lowercaseString;
    NSString* host = url.host.lowercaseString;
    if (!scheme.length || !host.length) return nil;
    NSInteger port = url.port ? url.port.integerValue : ([scheme isEqualToString:@"https"] ? 443 : ([scheme isEqualToString:@"http"] ? 80 : 0));
    return [NSString stringWithFormat:@"%@://%@:%ld", scheme, host, (long)port];
}

static inline bool WvPortSourceAllowed(NSString* expected, NSURL* source, bool mainFrame) {
    return mainFrame && expected != nil && [expected isEqualToString:WvPortOrigin(source)];
}
