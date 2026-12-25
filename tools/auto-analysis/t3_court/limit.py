"""Run a command with a time limit: after MINUTES the whole process tree stops (taskkill /T /F), exit 124.
Usage: limit.py MINUTES command args...  (no shell; the command and its args go as a list)."""
import subprocess, sys, time

minutes = float(sys.argv[1])
p = subprocess.Popen(sys.argv[2:])
t_end = time.time() + 60 * minutes
while p.poll() is None:
    if time.time() > t_end:
        print(f"[limit] over {minutes} min: the job stops", flush=True)
        subprocess.run(["taskkill", "/PID", str(p.pid), "/T", "/F"], capture_output=True, timeout=30)
        sys.exit(124)
    time.sleep(2)
sys.exit(p.returncode)
