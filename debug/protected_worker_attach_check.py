#!/usr/bin/env python3
"""Use no accounts; confirm that a live worker rejects same-user JVM attach."""
import json
import os
from pathlib import Path
import subprocess
import time

repo = Path(__file__).resolve().parent.parent
scratch = repo / 'test-runs/protected-accounts'
log = scratch / 'worker-attach-startup.log'
subprocess.run(['/opt/homebrew/opt/openjdk@21/bin/javac', '-d', str(scratch / 'checks'),
                str(repo / 'debug/ProtectedWorkerAttachFixture.java')], check=True)
control = subprocess.Popen(['/opt/homebrew/opt/openjdk@21/bin/java', '-cp', str(scratch / 'checks'),
                            'ProtectedWorkerAttachFixture'], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
try:
    time.sleep(.5)
    attached = subprocess.run(['/opt/homebrew/opt/openjdk@21/bin/jcmd', str(control.pid), 'VM.command_line'],
                              capture_output=True, text=True, timeout=20)
    assert attached.returncode == 0, 'Positive control could not attach: test environment cannot verify the boundary'
finally:
    control.kill(); control.wait()
with log.open('w') as errors:
    process = subprocess.Popen([str(repo / 'runtime/build/bin/macapk-runtime'), '--gms', 'protected-worker'],
                               env={'PATH': '/usr/bin:/bin', 'MACAPK_LOG_LEVEL': '7'},
                               stdin=subprocess.PIPE, stdout=subprocess.PIPE, stderr=errors)
    try:
        deadline = time.monotonic() + 15
        while time.monotonic() < deadline:
            if 'jni-critical-release=' in log.read_text():
                break
            if process.poll() is not None:
                raise AssertionError('Worker exited before JVM startup')
            time.sleep(.1)
        else:
            raise AssertionError('Worker JVM did not start')
        command = subprocess.run(['/opt/homebrew/opt/openjdk@21/bin/jcmd', str(process.pid), 'VM.command_line'],
                                 capture_output=True, text=True, timeout=20)
        assert command.returncode != 0, 'Same-user JVM attach unexpectedly succeeded'
        assert 'AttachNotSupportedException' in command.stderr, 'Unexpected diagnostic-tool failure'
        output, _ = process.communicate(b'{"op":"unsupported-test"}', timeout=10)
        rows = [json.loads(line) for line in output.decode().splitlines() if line.startswith('{')]
        assert rows and rows[-1].get('ok') is False, 'Unsupported worker operation must fail'
        print('PASS: live protected worker rejects same-user JVM attach and unsupported requests')
    finally:
        if process.poll() is None:
            process.kill()
            process.communicate()
