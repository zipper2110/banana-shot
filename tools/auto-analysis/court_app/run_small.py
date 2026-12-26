"""S5 court into the app, the small run (2026-12-26; the manager's GO: one run, not more than 5 minutes).
Parts, in order, each to its own file (D:/bananashot-lab/ws/s5/courtapp):
  1. old_vika: today (master build a_speed/s12) DeepSpeedCheckMain on Vika 51:26-52:11 (the known part: the spectator).
  2. new_vika: s5/court-app CourtAppCheckMain, Vika rows and gaps 3086-3131 s.
  3. new_yana: s5/court-app CourtAppCheckMain, Yana rows 528-1600 s and the windows of today's 9 deep finds.
The STOP file stops it before each part. Run it alone under the heavy lock (TIME) in limit.py 5.
Usage: run_small.py"""
import json, os, subprocess, sys, time

R = r"C:\w\banana-shot\.claude\worktrees\s5-speed-741909"
N = R + r"\target\native\windows-x64"
B = r"D:\bananashot-lab\ws\s5\courtapp"
JAVA = r"C:\Users\leetv\.jdks\temurin-25.0.2\bin\java.exe"
STOP = r"D:\bananashot-lab\ws\s5\a_arm\STOP"
CP = open(r"D:\bananashot-lab\ws\s5\qlook\cp.txt").read().strip()
OLD = [r"D:\bananashot-lab\ws\s5\a_speed\s12\test-classes", r"D:\bananashot-lab\ws\s5\a_speed\s12\classes"]
NEW = [B + r"\classes\test-classes", B + r"\classes\classes"]
CTX = r"D:\bananashot-lab\ws\s5\a_base\ctx_{}.json"
YANA_GAPS = "862.6-880.9,1470.8-1494.8,2952.0-2970.5,2978.5-3004.5,4012.9-4031.4,4115.4-4138.4,4255.3-4273.6,5849.8-5868.1"


def java(name, classes, main, args):
    af = os.path.join(B, f"args_{name}.txt")
    open(af, "w").write('-cp "' + ";".join(classes + [CP]).replace("\\", "/") + '"\n')
    props = ["-Xmx6g", "-Dbananashot.appDataDir=" + r"D:\bananashot-lab\ws\s5\a_grid\appdata",
             "-Dbananashot.webgpuPlugin=" + N + r"\onnxruntime-webgpu", "-Donnxruntime.native.path=" + N + r"\onnxruntime"]
    t = time.time()
    print(time.strftime("%H:%M:%S"), "PART", name, "starts", flush=True)
    rc = subprocess.run([JAVA, *props, "--enable-native-access=ALL-UNNAMED", f"@{af}", main, *args], cwd=B).returncode
    print(time.strftime("%H:%M:%S"), "PART", name, "rc", rc, "%.1f s" % (time.time() - t), flush=True)
    return rc


def main():
    vika = json.load(open(CTX.format("m1015")))
    vika["range"] = [3086.0, 3131.0]
    vctx = os.path.join(B, "ctx_m1015_vika.json")
    json.dump(vika, open(vctx, "w"))
    parts = [
        ("old_vika", OLD, "org.litvin.autodetect.rough.DeepSpeedCheckMain", [N, vctx, os.path.join(B, "old_vika.json")]),
        ("new_vika", NEW, "org.litvin.autodetect.rough.CourtAppCheckMain",
         [N, CTX.format("m1015"), os.path.join(B, "new_vika.json"), "3086-3131", "3086-3131"]),
        ("new_yana", NEW, "org.litvin.autodetect.rough.CourtAppCheckMain",
         [N, CTX.format("m1220"), os.path.join(B, "new_yana.json"), "528-1600", YANA_GAPS]),
    ]
    for name, classes, cls, args in parts:
        if os.path.exists(STOP):
            print("STOP file: stops before", name, flush=True)
            return 3
        rc = java(name, classes, cls, args)
        if rc:
            return rc
    return 0


if __name__ == "__main__":
    rc = main()
    print("RUN_RC=%d" % rc, flush=True)
    sys.exit(rc)
