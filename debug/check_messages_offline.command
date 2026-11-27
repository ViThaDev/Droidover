#!/bin/zsh
set -eu
task_dir="$(cd -- "$(dirname -- "$0")/.." && pwd)"
work="$task_dir/test-runs/shared-accounts"
umask 077
print 'Running the public Messages script offline (up to one minute)...'
if "$work/messages-public-web-check" "$work/public-satelliteLoader.html" "$work/messages-mw_b.js" > "$work/messages-offline-live.log" 2>&1; then
    print 'Offline comparison finished. Report saved; return to ChatGPT and reply done.'
else
    print 'Offline comparison reported a failure. Report saved; return to ChatGPT and reply done.'
fi
