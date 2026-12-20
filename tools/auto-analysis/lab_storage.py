"""Lab storage (cleanup iteration 2): what is on D:\\bananashot-lab, by category, and why.

    python tools/auto-analysis/lab_storage.py scan [--root D:/bananashot-lab] [--out <json>]

The scan only reads the disk. It does not go into junctions or symlinks: it lists each one as an item with its target.
It counts hard links. For each node it gives two sizes:
- "bytes" (listed): all its files; a file with more links counts once for each link.
- "freed": the bytes that a delete of the node frees, that is the files whose links are all inside the node.
It also gives the other nodes that share its hard links (top 5, with bytes), and the type breakdown.
The result goes to storage-scan.json (the dashboard page /storage reads it through /api/storage).

The tree: the top folders of the lab. ws: stream, then action folder, then its top subfolders. data and app: match
folder, then kind (kf frames, audio, video, features, net band, overlays, logs and others). The other top folders:
one more level. The notes (what, why, rebuild, source, advice) are in lab_storage_notes.json; the action state, the
last use and the link risks come from the scan and the lab plan, so they do not get old.
Disk work only: no heavy lock, no GPU. The dashboard starts the scan as a detached process (start_scan).
"""
import argparse
import json
import os
import re
import shutil
import subprocess
import sys
import time

HERE = os.path.dirname(os.path.abspath(__file__))
ROOT = "D:/bananashot-lab"
OUT = "D:/bananashot-lab/ws/mgr/storage-scan.json"
NOTES = os.path.join(HERE, "lab_storage_notes.json")
DEEP = {"ws": 4, "data": 3, "app": 3}       # the tree depth of these top folders; the others have 2
MATCH_KINDS = ("data", "app")
OUTSIDE = "(outside the lab or not scanned)"
TYPES = {"frames": (".jpg", ".jpeg", ".png", ".bmp", ".webp"),
         "video": (".mp4", ".mov", ".mkv", ".avi", ".h264", ".m4v"),
         "audio": (".flac", ".wav", ".mp3", ".m4a", ".aac"),
         "arrays": (".npy", ".npz"),
         "json": (".json", ".jsonl"),
         "logs": (".log", ".out", ".err")}
EXT_TYPE = {e: t for t, es in TYPES.items() for e in es}


def file_type(name):
    return EXT_TYPE.get(os.path.splitext(name)[1].lower(), "other")


def match_kind(name, is_dir):
    """The kind of a child of a data or app match folder."""
    n = name.lower()
    if is_dir:
        if n == "kf":
            return "kf frames"
        if n.startswith("overlay"):
            return "overlays"
        return "folder " + name
    if n.startswith("kf"):
        return "kf index"
    if n.startswith("feat_"):
        return "features (feat_*)"
    if n.startswith("net_band"):
        return "net band"
    if n.startswith("overlay"):
        return "overlays"
    t = file_type(n)
    return {"audio": "audio", "video": "video", "logs": "logs", "json": "json results", "arrays": "other arrays",
            "frames": "pictures"}.get(t, "other files")


def node_key(parts, is_dir_leaf=False):
    """The node of a file (parts = its path parts under the root) or of a folder (is_dir_leaf)."""
    dirs = list(parts) if is_dir_leaf else list(parts[:-1])
    if not dirs:
        return ("(root files)",)
    top = dirs[0]
    if top in MATCH_KINDS:
        if len(dirs) == 1:
            return (top,)
        if len(dirs) >= 3:
            return (top, dirs[1], match_kind(dirs[2], True))
        if is_dir_leaf:
            return (top, dirs[1])
        return (top, dirs[1], match_kind(parts[-1], False))
    return tuple(dirs[:DEEP.get(top, 2)])


class Node:
    __slots__ = ("bytes", "freed", "files", "types", "mtime", "atime", "jout", "jin", "kids", "shares")

    def __init__(self):
        self.bytes = self.freed = self.files = self.jout = self.jin = 0
        self.types, self.kids, self.shares = {}, {}, {}
        self.mtime = self.atime = 0.0


def scan(root=ROOT, beat=None):
    """Reads the tree under root. Returns (tree, junctions, stats). beat(n) is called every 20 000 files."""
    root = root.replace("\\", "/").rstrip("/")
    tree = Node()
    leaf_cache = {}
    multi = {}            # file id -> [size, nlink, [leaf keys]]
    junctions = []
    n = 0
    unique = 0
    errors = []

    def node(key):
        nd = tree
        for k in key:
            nd = nd.kids.setdefault(k, Node())
        return nd

    def prefixes(key):
        out = leaf_cache.get(key)
        if out is None:
            nd = tree
            out = [tree]
            for k in key:
                nd = nd.kids.setdefault(k, Node())
                out.append(nd)
            leaf_cache[key] = out
        return out

    stack = [(root, ())]
    while stack:
        d, rel = stack.pop()
        try:
            entries = list(os.scandir(d))
        except OSError as e:
            errors.append([d, str(e)])
            continue
        for e in entries:
            parts = rel + (e.name,)
            try:
                link = e.is_symlink() or e.is_junction()
            except OSError:
                link = False
            if link:
                try:
                    target = os.readlink(e.path)
                except OSError as ex:
                    target = f"(unreadable: {ex})"
                t = target[4:] if target.startswith("\\\\?\\") else target
                t = t.replace("\\", "/")
                inside = t.lower().startswith(root.lower() + "/")
                key = node_key(parts[:-1], True) if len(parts) > 1 else ()
                tkey = node_key(tuple(t[len(root) + 1:].split("/")), True) if inside else None
                junctions.append({"path": "/".join(parts), "target": t, "kind": "junction" if e.is_junction() else "symlink",
                                  "node": "/".join(key), "targetInLab": inside,
                                  "targetNode": "/".join(tkey) if tkey else None})
                for p in prefixes(node_key(parts[:-1], True) if len(parts) > 1 else ()):
                    p.jout += 1
                if inside:
                    for p in prefixes(tkey):
                        p.jin += 1
                continue
            if e.is_dir(follow_symlinks=False):
                stack.append((e.path, parts))
                continue
            try:
                st = os.stat(e.path, follow_symlinks=False)
            except OSError as ex:
                errors.append([e.path, str(ex)])
                continue
            key = node_key(parts)
            ty = file_type(e.name)
            for p in prefixes(key):
                p.bytes += st.st_size
                p.files += 1
                p.types[ty] = p.types.get(ty, 0) + st.st_size
                if st.st_mtime > p.mtime:
                    p.mtime = st.st_mtime
                if st.st_atime > p.atime:
                    p.atime = st.st_atime
            if st.st_nlink > 1:
                m = multi.get(st.st_ino)
                if m is None:
                    multi[st.st_ino] = [st.st_size, st.st_nlink, [key]]
                    unique += st.st_size
                else:
                    m[2].append(key)
            else:
                unique += st.st_size
                for p in prefixes(key):
                    p.freed += st.st_size
            n += 1
            if beat and n % 20000 == 0:
                beat(n)
    # hard links: freed at the lowest node that holds all links; shares between the nodes on each level
    sigs = {}
    for size, nlink, keys in multi.values():
        complete = len(keys) >= nlink
        if complete:
            lca = keys[0]
            for k in keys[1:]:
                i = 0
                while i < len(lca) and i < len(k) and lca[i] == k[i]:
                    i += 1
                lca = lca[:i]
            for p in prefixes(lca):
                p.freed += size
        sig = (tuple(sorted(set(keys))), complete)
        sigs[sig] = sigs.get(sig, 0) + size
    for (keys, complete), size in sigs.items():
        depth = max(len(k) for k in keys)
        for dep in range(1, depth + 1):
            groups = {k[:dep] for k in keys}          # a shorter key stays as it is: a share with a higher node
            if len(groups) < 2 and complete:
                continue
            for a in groups:
                if len(a) != dep:
                    continue
                sh = node(a).shares
                for b in groups:
                    if b != a:
                        name = "/".join(b)
                        sh[name] = sh.get(name, 0) + size
                if not complete:
                    sh[OUTSIDE] = sh.get(OUTSIDE, 0) + size
    stats = {"files": n, "uniqueBytes": unique, "multiLinkFiles": len(multi), "errors": errors[:200],
             "errorCount": len(errors)}
    return tree, junctions, stats


def to_json(nd, name, path):
    out = {"name": name, "path": path, "bytes": nd.bytes, "freed": nd.freed, "files": nd.files,
           "types": dict(sorted(nd.types.items(), key=lambda x: -x[1])),
           "mtime": time.strftime("%Y-%m-%d %H:%M", time.localtime(nd.mtime)) if nd.mtime else None,
           "atime": time.strftime("%Y-%m-%d %H:%M", time.localtime(nd.atime)) if nd.atime else None,
           "junctionsOut": nd.jout, "junctionsIn": nd.jin,
           "shares": [list(x) for x in sorted(nd.shares.items(), key=lambda x: -x[1])[:5]]}
    kids = [to_json(c, k, (path + "/" if path else "") + k) for k, c in nd.kids.items()]
    direct = nd.bytes - sum(c["bytes"] for c in kids)
    if kids and direct > 0:
        kids.append({"name": "(files here)", "path": (path + "/" if path else "") + "(files here)", "bytes": direct,
                     "freed": None, "files": nd.files - sum(c["files"] for c in kids), "types": {}, "children": []})
    out["children"] = sorted(kids, key=lambda c: -c["bytes"])
    return out


def last_access_recorded():
    """True or False from 'fsutil behavior query disablelastaccess' (0 and 2: recorded), None if it is not known."""
    try:
        r = subprocess.run(["fsutil", "behavior", "query", "disablelastaccess"], capture_output=True, timeout=10)
        m = re.search(rb"=\s*(\d)", r.stdout)
        return None if m is None else m.group(1) in (b"0", b"2")
    except (OSError, subprocess.SubprocessError):
        return None


def run_scan(root=ROOT, out=OUT):
    running = out + ".running"
    t0 = time.time()

    def beat(n):
        with open(running, "w", encoding="utf-8") as f:
            json.dump({"pid": os.getpid(), "started": t0, "beat": time.time(), "files": n}, f)

    beat(0)
    try:
        tree, junctions, stats = scan(root, beat)
        du = shutil.disk_usage(root)
        res = {"scanTime": time.strftime("%Y-%m-%d %H:%M:%S"), "seconds": round(time.time() - t0, 1), "root": root,
               "disk": {"total": du.total, "used": du.used, "free": du.free}, "stats": stats,
               "lastAccessRecorded": last_access_recorded(),
               "tree": to_json(tree, os.path.basename(root), ""), "junctions": junctions}
        tmp = out + ".tmp"
        with open(tmp, "w", encoding="utf-8") as f:
            json.dump(res, f)
        os.replace(tmp, out)
        return res
    finally:
        try:
            os.remove(running)
        except OSError:
            pass


# ---------------------------------------------------------------- the dashboard side (lab_dash.py)
def scan_running(out=OUT):
    """The running scan ({"files", "started"}), or None. A scan writes a beat at least every 20 000 files."""
    try:
        with open(out + ".running", encoding="utf-8") as f:
            r = json.load(f)
        return r if time.time() - r.get("beat", 0) < 300 else None
    except (OSError, ValueError):
        return None


def start_scan(out=OUT):
    """Starts the scan as a detached process (read only, no lock). Returns a short result text."""
    if scan_running(out):
        return "a scan is already running"
    flags = 0x00000008 | 0x00000200 | 0x08000000      # DETACHED_PROCESS, CREATE_NEW_PROCESS_GROUP, CREATE_NO_WINDOW
    log = open(out + ".log", "w", encoding="utf-8")
    subprocess.Popen([sys.executable, os.path.abspath(__file__), "scan", "--out", out], stdout=log, stderr=log,
                     stdin=subprocess.DEVNULL, creationflags=flags if os.name == "nt" else 0, close_fds=True)
    return "scan started"


_cache = {"key": None, "data": None}


def action_of(path):
    """The plan action of a ws node: ws/<stream>/a123 -> A123, ws/<stream>/e123 -> E123 (a journal row)."""
    parts = path.split("/")
    if len(parts) >= 3 and parts[0] == "ws":
        m = re.fullmatch(r"([ae])(\d+)", parts[2].lower())
        if m:
            return ("A" if m.group(1) == "a" else "E") + m.group(2)
    return None


OPEN = {"running", "waiting", "queued", "planned", "in_progress", "blocked"}


def action_state(aid, states, journal):
    """(state, note): open, closed or unknown, from the plan (with the live status) or the journal row."""
    if aid is None:
        return None
    if aid.startswith("A"):
        s = states.get(aid)
        if s is None:
            return {"id": aid, "state": "unknown", "note": "not in the lab plan"}
        return {"id": aid, "state": "open" if s in OPEN else "closed", "status": s}
    row = journal.get(aid)
    if row is None:
        return {"id": aid, "state": "unknown", "note": "no journal row"}
    refs = sorted(set(re.findall(r"\bA\d+\b", row)))
    open_refs = [r for r in refs if states.get(r) in OPEN]
    return {"id": aid, "state": "open" if open_refs else "closed", "refs": refs, "openRefs": open_refs,
            "note": "journal row" + (" names open " + ", ".join(open_refs) if open_refs else "")}


def journal_rows(text):
    rows = {}
    for line in text.splitlines():
        m = re.match(r"^\|\s*(E\d+)\s*\|", line)
        if m:
            rows.setdefault(m.group(1), line)
    return rows


def api(states, journal_text, out=OUT, notes_path=NOTES):
    """The page data: the scan, the notes and the action state of each ws action node."""
    try:
        key = (os.path.getmtime(out), os.path.getmtime(notes_path) if os.path.isfile(notes_path) else 0)
    except OSError:
        return {"error": f"no scan yet: {out}", "running": scan_running(out)}
    if _cache["key"] != key:
        with open(out, encoding="utf-8") as f:
            data = json.load(f)
        notes = {}
        if os.path.isfile(notes_path):
            with open(notes_path, encoding="utf-8") as f:
                notes = json.load(f).get("notes", {})
        _cache["key"], _cache["data"], _cache["notes"] = key, data, notes
    data, notes = _cache["data"], _cache["notes"]
    journal = journal_rows(journal_text)
    acts = {}

    def walk(nd):
        a = action_of(nd["path"])
        if a and nd["path"].count("/") == 2:
            acts[nd["path"]] = action_state(a, states, journal)
        for c in nd.get("children", []):
            walk(c)
    walk(data["tree"])
    return dict(data, notes=notes, actions=acts, running=scan_running(out))


def main():
    ap = argparse.ArgumentParser()
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("scan")
    s.add_argument("--root", default=ROOT)
    s.add_argument("--out", default=OUT)
    a = ap.parse_args()
    r = run_scan(a.root, a.out)
    st = r["stats"]
    print(f"{st['files']} files, listed {r['tree']['bytes'] / 2**30:.1f} GB, unique {st['uniqueBytes'] / 2**30:.1f} GB, "
          f"{len(r['junctions'])} junctions, {st['errorCount']} errors, {r['seconds']} s -> {a.out}")


if __name__ == "__main__":
    main()
