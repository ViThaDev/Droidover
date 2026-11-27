#!/bin/zsh
set -eu
task_dir="$(cd -- "$(dirname -- "$0")/.." && pwd)"
report_dir="$task_dir/test-runs/shared-accounts"
mkdir -p "$report_dir"
umask 077
report="$report_dir/live-diagnostics.json"
if "/Applications/Mac.apk.app/Contents/MacOS/MacApk" --protected-diagnostics > "$report.tmp"; then
    mv -f "$report.tmp" "$report"
    print 'Account error report saved. Return to ChatGPT and select Done.'
else
    mv -f "$report.tmp" "$report"
    print 'The service also failed this check. Its error was saved; return to ChatGPT and select Done.'
fi
