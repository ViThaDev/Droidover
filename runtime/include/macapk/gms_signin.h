// gms_signin.h -- the Google sign-in window.
//
// Used only by the protected account service. Android app processes cannot
// obtain the intermediate Google credential. The user enters credentials on
// Google's page in a nonpersistent WebKit store. This is an unofficial Google
// device sign-in flow and Google may reject it; browser OAuth is separate.
#pragma once

#include <string>
#include <functional>

/// Present the sign-in window and block until the user finishes, cancels, or the
/// flow times out.
///
/// SAFE FROM ANY THREAD. AppKit work is marshalled onto the main queue and the
/// caller waits, which is the same one-directional pattern webview_bridge.mm
/// documents: a guest thread may park waiting on the main thread, the main
/// thread never waits on a guest thread, so there is no cycle. Calling it ON the
/// main thread would deadlock, so that case runs the flow inline instead.
///
/// @return the raw `oauth_token` value, or an empty string when the user
///         cancelled or the flow failed. An empty string is never an error to
///         report as such -- the caller distinguishes cancel from failure by
///         asking whether anything was signed in afterwards.
std::string MacApkPresentGoogleSignIn(std::function<bool()> cancelled = {});

/// True while a sign-in window is on screen. The in-app path uses this so a
/// second licence check cannot stack a second window on top of the first.
bool MacApkGoogleSignInActive();
