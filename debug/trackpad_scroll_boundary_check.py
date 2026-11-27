#!/usr/bin/env python3
"""Exercise the actual AppKit gesture handler with synthetic phase events."""
from pathlib import Path
import subprocess
import tempfile

root = Path(__file__).resolve().parent.parent
source = (root / "runtime/src/cocoa_bridge.mm").read_text()
start = '- (void)macapkScrollAt:(NSPoint)p dx:(CGFloat)dx dy:(CGFloat)dy precise:(BOOL)precise\n                 phase:(NSEventPhase)ph momentumPhase:(NSEventPhase)mph {'
begin = source.index(start, source.index("- (void)scrollWheel:(NSEvent*)event {"))
end = source.index("\n// Forward a host keyboard event", begin)
# The standalone AppKit fixture exercises the legacy non-Authenticator path.
# JNI routing is exercised separately by PreciseScrollRoutingCheck.
handler = source[begin:end]
route_start = handler.index("    // Authenticator's standard list")
route_end = handler.index("    // A classic wheel step", route_start)
handler = handler[:route_start] + handler[route_end:]
fixture = '#import <AppKit/AppKit.h>\n#include <cmath>\n#include <cstdlib>\n#include <vector>\n#include <cassert>\nstruct E {int action; NSPoint point;}; static std::vector<E> events;\n@interface Fixture : NSObject { @public BOOL _scrollActive, _scrollDownSent; NSPoint _scrollAnchor, _scrollAcc; }\n- (void)macapkScrollAt:(NSPoint)p dx:(CGFloat)dx dy:(CGFloat)dy precise:(BOOL)precise phase:(NSEventPhase)ph momentumPhase:(NSEventPhase)mph;\n- (BOOL)macapkWheelToQueueAt:(NSPoint)p v:(CGFloat)v h:(CGFloat)h;\n- (void)macapkTrackpadClaimForScroll;\n- (void)dispatchTouchAction:(int)a atPoint:(NSPoint)p;\n@end\n@implementation Fixture\n- (BOOL)macapkWheelToQueueAt:(NSPoint)p v:(CGFloat)v h:(CGFloat)h { return NO; }\n- (void)macapkTrackpadClaimForScroll {}\n- (void)dispatchTouchAction:(int)a atPoint:(NSPoint)p { events.push_back({a,p}); }\n' + handler + '\n@end\nint main() { @autoreleasepool { Fixture *f=[Fixture new]; NSPoint p=NSMakePoint(50,50);\n[f macapkScrollAt:p dx:0 dy:10 precise:YES phase:NSEventPhaseBegan momentumPhase:NSEventPhaseNone];\n[f macapkScrollAt:p dx:0 dy:-20 precise:YES phase:NSEventPhaseChanged momentumPhase:NSEventPhaseNone];\n[f macapkScrollAt:p dx:0 dy:5 precise:YES phase:NSEventPhaseEnded momentumPhase:NSEventPhaseNone];\nassert(events.size()==5); assert(events[0].action==0); assert(events[1].point.y==40); assert(events[2].point.y==60); assert(events[3].point.y==55); assert(events[4].action==3);\nevents.clear(); [f macapkScrollAt:p dx:0 dy:2 precise:YES phase:NSEventPhaseBegan momentumPhase:NSEventPhaseNone]; [f macapkScrollAt:p dx:0 dy:1 precise:YES phase:NSEventPhaseEnded momentumPhase:NSEventPhaseNone]; assert(events.empty());\nevents.clear(); [f macapkScrollAt:p dx:0 dy:15 precise:YES phase:NSEventPhaseBegan momentumPhase:NSEventPhaseNone]; [f macapkScrollAt:p dx:0 dy:0 precise:YES phase:NSEventPhaseEnded momentumPhase:NSEventPhaseNone]; assert(events.size()==3 && events[2].action==1);\n} }\n'
with tempfile.TemporaryDirectory(prefix="macapk-scroll-boundary-") as directory:
    path = Path(directory) / "fixture.mm"
    executable = Path(directory) / "fixture"
    path.write_text(fixture)
    subprocess.run(["clang++", "-std=c++17", "-fobjc-arc", "-framework", "Cocoa", str(path), "-o", str(executable)], check=True)
    subprocess.run([str(executable)], check=True)
print("PASS: trackpad begin/end displacement, direction change, tap protection and release")
