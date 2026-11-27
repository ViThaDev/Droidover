#!/bin/zsh
set -eu
task_dir="$(cd -- "$(dirname -- "$0")/.." && pwd)"
report="$task_dir/test-runs/shared-accounts/trusted-types-live.log"
umask 077
print 'Running a local browser check (up to one minute)...'
if "$task_dir/test-runs/shared-accounts/trusted-types-check" > "$report" 2>&1; then
    print 'Local browser compatibility check passed. Report saved; return to ChatGPT and reply done.'
else
    print 'Local browser compatibility check reported a failure. Report saved; return to ChatGPT and reply done.'
fi
