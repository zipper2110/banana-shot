"""S5 deep speed: run one lab main of a build snapshot (old / new) with the app natives (WebGPU) and the lab app data.
Use: run.py <build> <main> [args]"""
import os, subprocess, sys
R = r"C:\w\banana-shot\.claude\worktrees\s5-speed-741909"
N = R + r"\target\native\windows-x64"
B = r"D:\bananashot-lab\ws\s5\a_speed"
JAVA = r"C:\Users\leetv\.jdks\temurin-25.0.2\bin\java.exe"


def java(build, main, *args, log=None, extra=()):
    cp = ";".join([B + "\\" + build + r"\test-classes", B + "\\" + build + r"\classes", open(os.path.join(B, "cp.txt")).read().strip()])
    af = os.path.join(B, f"args_{build}.txt")
    open(af, "w").write('-cp "' + cp.replace("\\", "/") + '"\n')
    props = ["-Xmx4g", "-Dbananashot.appDataDir=" + r"D:\bananashot-lab\ws\s5\a_grid\appdata", "-Dbananashot.webgpuPlugin=" + N + r"\onnxruntime-webgpu",
             "-Donnxruntime.native.path=" + N + r"\onnxruntime"]
    cmd = [JAVA, *props, *extra, "--enable-native-access=ALL-UNNAMED", f"@{af}", "org.litvin.autodetect.rough." + main, *args]
    out = open(log, "a") if log else None
    return subprocess.run(cmd, cwd=B, stdout=out, stderr=subprocess.STDOUT if out else None).returncode


if __name__ == "__main__":
    sys.exit(java(sys.argv[1], sys.argv[2], *sys.argv[3:]))
