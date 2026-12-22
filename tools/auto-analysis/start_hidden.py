"""Starts a command as a detached process with no window (gap program, 2026-12-22, the user saw 5 console windows).

The process does not belong to the Claude session, so it continues when the session ends or crashes. Without the
hidden start, WMI opens a console window for each job: it covers the user's screen, and a closed window stops the job.

Use:
    python start_hidden.py <log file> <command> [args...]
The output of the command goes to the log file. The script prints the process ID. Standard library only.
"""
import base64
import subprocess
import sys


def main():
    if len(sys.argv) < 3:
        sys.exit(__doc__)
    log, command = sys.argv[1], subprocess.list2cmdline(sys.argv[2:])
    line = f'cmd.exe /s /c "{command} > "{log}" 2>&1"'.replace("'", "''")
    script = (
        "$s = New-CimInstance -ClassName Win32_ProcessStartup -ClientOnly -Property @{ShowWindow=[uint16]0}; "
        f"$r = Invoke-CimMethod -ClassName Win32_Process -MethodName Create -Arguments @{{CommandLine='{line}'; "
        "ProcessStartupInformation=$s}; \"$($r.ReturnValue) $($r.ProcessId)\""
    )
    encoded = base64.b64encode(script.encode("utf-16-le")).decode()
    out = subprocess.run(["powershell", "-NoProfile", "-EncodedCommand", encoded], capture_output=True, text=True)
    code, _, pid = out.stdout.strip().partition(" ")
    if code != "0":
        sys.exit(f"not started: {out.stdout} {out.stderr}")
    print(pid)


if __name__ == "__main__":
    main()
