"""A blind page for the user: the true ball place of ordinary moments, one moment at a time (layer 1a library).

build: makes a short loop (about 1.2 s, 1920x1080, H.264) and the still picture (3840x2160 JPEG) of each moment of a list,
       and <out>/click.json with the order of the moments (the list order, and some moments a second time, by lot, to measure
       how exact the clicks are).
    python ball_click.py build <list.json> <pts.npy> <out> [--n 5] [--repeats 5]
The page is a part of the case page server: python ball_case_page.py serve <cases> --click <out>, then /click.
The page shows no model find, no letter and no proposal. Each answer goes at once into <out>/user.json:
{"answers": {"<slot>": {"state": "ball|none|hidden|unsure", "x4k", "y4k", "x", "y", "frame", "t", ...}}, "at": <slot>}.
Places: px of the picture as a person sees it (the rotation of the video applied, as ffmpeg shows it, the same as the
pictures of the library); x4k, y4k in 3840x2160, x, y in 1920x1080.
"""
import argparse, datetime, json, os, random, subprocess, sys, threading

W4, H4 = 3840, 2160
BEFORE, AFTER = 42, 30          # pictures of the loop before and after the moment (60 a second: 0.7 s and 0.5 s)
STATES = ("ball", "none", "hidden", "unsure")
_LOCK = threading.Lock()


def exact(video, t, n, vf=None, out=None, pix="bgr24"):
    """The ffmpeg command for the n pictures from the first picture at time t or later (seconds, as pts.npy): a seek 1 s before,
    the real times (-copyts) and a select by time, so no picture is skipped or repeated (the method of the case tools)."""
    f = "select=gte(t\\,%.6f)" % (t - 0.004) + ("," + vf if vf else "")
    cmd = ["ffmpeg", "-v", "error", "-nostdin", "-threads", "1", "-ss", "%.6f" % max(0.0, t - 1.0), "-copyts", "-i", video,
           "-vf", f, "-fps_mode", "passthrough", "-frames:v", str(n)]
    return cmd + (out if out else ["-f", "rawvideo", "-pix_fmt", pix, "-"])


def slots(moments, repeats, seed):
    """The order of the page: the moments in list order, and [repeats] moments by lot a second time, each at a place by lot
    at least a third of the list after its first time (at the end for a short list)."""
    order = [dict(m, repeat=False) for m in moments]
    rnd = random.Random(seed)
    gap = max(1, len(moments) // 3)
    for m in rnd.sample(moments, min(repeats, len(moments))):
        first = next(i for i, o in enumerate(order) if o["n"] == m["n"] and not o["repeat"])
        lo = first + gap + 1
        at = len(order) if lo >= len(order) else rnd.randint(lo, len(order))
        order.insert(at, dict(m, repeat=True))
    return [dict(o, k=k) for k, o in enumerate(order)]


def build(list_path, pts_path, out, n=None, repeats=5, seed=20270106, quality=90, crf=26):
    import numpy as np, cv2
    src = json.load(open(list_path, encoding="utf-8"))
    video = src["video"]
    pts = np.load(pts_path)
    moments = src["moments"][:n] if n else src["moments"]
    media = os.path.join(out, "media")
    os.makedirs(media, exist_ok=True)
    for m in moments:
        f = int(m["frame"])
        assert abs(float(pts[f]) - float(m["t"])) < 0.002, ("the list time is not the picture time", m)
        still, loop = os.path.join(media, "m%d.jpg" % f), os.path.join(media, "m%d.mp4" % f)
        if not os.path.exists(still):
            b = subprocess.run(exact(video, float(pts[f]), 1), capture_output=True, check=True).stdout
            assert len(b) == W4 * H4 * 3, ("not a 3840x2160 picture", f, len(b))
            cv2.imwrite(still + ".tmp.jpg", np.frombuffer(b, np.uint8).reshape(H4, W4, 3), [cv2.IMWRITE_JPEG_QUALITY, quality])
            os.replace(still + ".tmp.jpg", still)
        a = max(0, f - BEFORE)
        if not os.path.exists(loop):
            subprocess.run(exact(video, float(pts[a]), f + AFTER - a + 1, "setpts=PTS-STARTPTS,scale=1920:1080:flags=area",
                                 ["-an", "-c:v", "libx264", "-preset", "medium", "-crf", str(crf), "-pix_fmt", "yuv420p",
                                  "-movflags", "+faststart", "-y", loop + ".tmp.mp4"]), check=True)
            os.replace(loop + ".tmp.mp4", loop)
        m["still"], m["loop"] = os.path.basename(still), os.path.basename(loop)
        m["loopFirst"], m["moment"] = a, round(float(pts[f] - pts[a]), 4)
        m["stillBytes"], m["loopBytes"] = os.path.getsize(still), os.path.getsize(loop)
        print("moment", m["n"], "picture", f, "still %.2f MB loop %.2f MB" % (m["stillBytes"] / 1e6, m["loopBytes"] / 1e6), flush=True)
    meta = {"video": os.path.basename(video), "list": list_path, "pts": pts_path, "repeatSeed": seed, "repeats": repeats,
            "size": [W4, H4], "coords": "px of the picture as a person sees it (rotation applied, as ffmpeg shows it)",
            "slots": slots(moments, repeats, seed)}
    json.dump(meta, open(os.path.join(out, "click.json"), "w", encoding="utf-8"), indent=1)
    print("slots", len(meta["slots"]), "MB", round(sum(m["stillBytes"] + m["loopBytes"] for m in moments) / 1e6, 1))


def load(path, default):
    try:
        return json.load(open(path, encoding="utf-8"))
    except (OSError, ValueError):
        return default


def answer(user, meta, e, now):
    """user.json after the message e of the page: {"k", "state", "x4k", "y4k", "zoom"} (an answer) or {"at": k} (the place)."""
    user.setdefault("reader", "the user"); user.setdefault("blind", True); user.setdefault("coords", meta["coords"])
    user.setdefault("video", meta["video"]); user.setdefault("answers", {})
    by = {s["k"]: s for s in meta["slots"]}
    if "at" in e:
        if int(e["at"]) in by:
            user["at"] = int(e["at"])
        return user
    k = int(e["k"])
    if k not in by or e.get("state") not in STATES:
        raise ValueError("no such moment or state")
    s = by[k]
    a = {"k": k, "n": s["n"], "frame": s["frame"], "t": s["t"], "group": s.get("group"), "repeat": s["repeat"],
         "state": e["state"], "at": now}
    if e["state"] == "ball":
        x, y = round(float(e["x4k"]), 1), round(float(e["y4k"]), 1)
        if not (0 <= x <= W4 and 0 <= y <= H4):
            raise ValueError("the place is outside the picture")
        a.update(x4k=x, y4k=y, x=round(x / 2, 2), y=round(y / 2, 2), zoom=e.get("zoom"))
    user["answers"][str(k)] = a
    user["at"] = k
    return user


def get(h, d, p):
    """GET of the server for /click...; True when it answered."""
    if p in ("/click", "/click/"):
        h.send(200, PAGE.encode("utf-8"), "text/html; charset=utf-8"); return True
    if p == "/click/data":
        meta = load(os.path.join(d, "click.json"), None)
        if meta is None:
            h.send(404, b"no click.json", "text/plain"); return True
        h.send(200, json.dumps({"slots": [{k: s.get(k) for k in ("k", "still", "loop", "moment")} for s in meta["slots"]],
                                "user": load(os.path.join(d, "user.json"), {})}).encode(), "application/json"); return True
    if p.startswith("/click/media/"):
        name = p[len("/click/media/"):]
        f = os.path.join(d, "media", name)
        if "/" not in name and "\\" not in name and ".." not in name and os.path.isfile(f):
            h.send(200, open(f, "rb").read(), "video/mp4" if name.endswith(".mp4") else "image/jpeg"); return True
    return False


def post(h, d, p, body):
    if p != "/click/answer":
        return False
    meta = load(os.path.join(d, "click.json"), None)
    path = os.path.join(d, "user.json")
    try:
        with _LOCK:
            u = answer(load(path, {}), meta, json.loads(body or b"{}"), datetime.datetime.now().isoformat(timespec="seconds"))
            json.dump(u, open(path + ".tmp", "w", encoding="utf-8"), indent=1)
            os.replace(path + ".tmp", path)
    except (ValueError, KeyError, TypeError) as x:
        h.send(400, str(x).encode(), "text/plain"); return True
    h.send(200, json.dumps({"ok": True, "answered": len(u["answers"])}).encode(), "application/json")
    return True


PAGE = r"""<!DOCTYPE html><html lang="en"><head><meta charset="utf-8"><title>Where is the ball?</title>
<meta name="viewport" content="width=device-width,initial-scale=1">
<style>
:root{--bg:#0d1117;--fg:#e6edf3;--dim:#8b949e;--line:#30363d;--btn:#21262d;--acc:#2f81f7;--ok:#3fb950;--warn:#d29922}
*{box-sizing:border-box}html,body{margin:0;height:100%;background:var(--bg);color:var(--fg);font:14px system-ui,sans-serif;overflow:hidden}
#top{height:44px;display:flex;align-items:center;gap:16px;padding:0 12px;border-bottom:1px solid var(--line)}
#top b{font-size:15px}#help{color:var(--dim);flex:1;white-space:nowrap;overflow:hidden;text-overflow:ellipsis}
#prog{white-space:nowrap}#saved{color:var(--ok);min-width:60px}
#stage{position:absolute;top:44px;bottom:56px;left:0;right:0;cursor:crosshair}canvas{display:block}
#bar{position:absolute;bottom:0;left:0;right:0;height:56px;display:flex;align-items:center;gap:8px;padding:0 12px;border-top:1px solid var(--line)}
button{background:var(--btn);color:var(--fg);border:1px solid var(--line);border-radius:6px;padding:8px 12px;font:inherit;cursor:pointer}
button:hover{border-color:var(--acc)}button.on{border-color:var(--ok);color:var(--ok)}
kbd{color:var(--dim);font-size:12px;margin-left:4px}
#state{margin-left:auto;color:var(--dim)}#time{position:absolute;left:12px;right:12px;bottom:60px;height:6px;background:var(--line);border-radius:3px;pointer-events:none}
#time i{position:absolute;top:0;bottom:0;left:0;background:var(--acc);border-radius:3px}#time s{position:absolute;top:-4px;bottom:-4px;width:2px;background:var(--warn)}
#done,#intro{position:absolute;inset:44px 0 0 0;background:var(--bg);display:none;align-items:center;justify-content:center;flex-direction:column;gap:12px;font-size:18px}
#intro ul{max-width:720px;line-height:1.6;font-size:15px;margin:0}#intro>b{font-size:18px}</style></head><body>
<div id="top"><b>Where is the ball?</b><span id="help">Click the centre of the ball in play. Wheel: zoom at the mouse. Drag: move. 0: whole picture. ?: help</span><span id="saved"></span><span id="prog"></span></div>
<div id="stage"><canvas id="cv"></canvas></div><div id="time"><i></i><s></s></div>
<div id="bar">
<button data-s="none">No ball in play<kbd>N</kbd></button><button data-s="hidden">Hidden<kbd>H</kbd></button>
<button data-s="unsure">Not sure<kbd>U</kbd></button><button id="back">Back<kbd>B</kbd></button><button id="next">Next<kbd>Space</kbd></button>
<button id="replay">Loop again<kbd>R</kbd></button><span id="state"></span></div>
<div id="intro"><b>Where is the ball in play?</b><ul>
<li>For each moment, a short loop plays first at half speed (about 2.5 s): look where the ball flies.</li>
<li>Then the still picture of the moment stays. Click the centre of the ball in play. A click during the loop stops it.</li>
<li>Only the ball in play counts: not a ball that lies on the ground or is in a hand or a pocket.</li>
<li>Far balls are small: zoom with the wheel at the mouse (or + and -), drag to move, 0 shows the whole picture again.</li>
<li>Between points (no ball flies or bounces in play): <b>No ball in play</b> (N). The ball is behind a person or a net post: <b>Hidden</b> (H). You cannot decide: <b>Not sure</b> (U).</li>
<li>Each answer is saved at once, and the next moment comes. Back (B) shows the moment before: a new click or button replaces its answer. You can stop and come back later.</li>
<li>Some moments come a second time. This measures how exact a click is; please answer them as the others.</li></ul>
<button id="start">Start</button></div>
<div id="done"><div>All moments have an answer. Thank you!</div><div id="left" style="color:var(--dim);font-size:14px"></div><button id="again">Look at the answers again</button></div>
<script>
const $=q=>document.querySelector(q),cv=$('#cv'),g=cv.getContext('2d'),W=3840,H=2160,RATE=0.5;
let S=[],U={},k=0,view=null,img=null,vid=null,mode='still',down=null,mouse=[0,0],timer=0;const cache={};
const TXT={none:'No ball in play',hidden:'Hidden',unsure:'Not sure'};
function blob(name){return cache[name]||(cache[name]=fetch('/click/media/'+name).then(r=>{if(!r.ok)throw Error(name);return r.blob()}).then(b=>URL.createObjectURL(b)))}
function fit(){const r=$('#stage').getBoundingClientRect();cv.width=r.width;cv.height=r.height;const s=Math.min(r.width/W,r.height/H);view={s,ox:(r.width-W*s)/2,oy:(r.height-H*s)/2}}
function toImg(x,y){return[(x-view.ox)/view.s,(y-view.oy)/view.s]}
function zoom(f,x,y){const[a,b]=toImg(x,y);const min=Math.min(cv.width/W,cv.height/H);view.s=Math.max(min,Math.min(view.s*f,40));view.ox=x-a*view.s;view.oy=y-b*view.s;draw()}
function draw(){g.setTransform(1,0,0,1,0,0);g.fillStyle='#000';g.fillRect(0,0,cv.width,cv.height);
 g.setTransform(view.s,0,0,view.s,view.ox,view.oy);g.imageSmoothingEnabled=view.s<2;
 if(mode==='loop'&&vid&&vid.readyState>=2)g.drawImage(vid,0,0,W,H);else if(img&&img.complete)g.drawImage(img,0,0,W,H);
 g.setTransform(1,0,0,1,0,0);const a=U.answers&&U.answers[S[k].k];
 if(mode==='still'&&a&&a.state==='ball'){const x=view.ox+a.x4k*view.s,y=view.oy+a.y4k*view.s,r=Math.max(10,8*view.s);
  g.strokeStyle='#3fb950';g.lineWidth=2;g.beginPath();g.arc(x,y,r,0,7);g.stroke();g.beginPath();g.moveTo(x-r-6,y);g.lineTo(x-r+3,y);g.moveTo(x+r-3,y);g.lineTo(x+r+6,y);g.stroke()}
 if(mode==='loop'&&vid){const d=vid.duration||1;$('#time i').style.width=(100*vid.currentTime/d)+'%';$('#time s').style.left=(100*S[k].moment/d)+'%'}
 $('#time').style.display=mode==='loop'?'block':'none'}
function frame(){if(mode==='loop'){draw();requestAnimationFrame(frame)}}
function status(){const n=U.answers?Object.keys(U.answers).length:0;$('#prog').textContent=`Moment ${k+1} of ${S.length} · ${n} answered`;
 const a=U.answers&&U.answers[S[k].k];$('#state').textContent=a?(a.state==='ball'?'Your answer: the ball here (green ring)':'Your answer: '+TXT[a.state]):(mode==='loop'?'Loop: look where the ball flies':'Click the ball, or choose a button');
 document.querySelectorAll('[data-s]').forEach(b=>b.classList.toggle('on',!!a&&a.state===b.dataset.s))}
async function show(i,loop=true){k=Math.max(0,Math.min(S.length-1,i));clearTimeout(timer);$('#done').style.display='none';
 fit();img=new Image();const s=S[k];img.onload=()=>{if(mode==='still')draw()};img.src=await blob(s.still);
 send({at:s.k});if(S[k+1]){blob(S[k+1].still);blob(S[k+1].loop)}
 const answered=U.answers&&U.answers[s.k];if(loop&&!answered)playLoop();else{mode='still';draw()}status()}
async function playLoop(){const s=S[k];if(vid){vid.pause();vid.remove()}vid=document.createElement('video');vid.muted=true;vid.playsInline=true;
 vid.defaultPlaybackRate=RATE;vid.src=await blob(s.loop);vid.playbackRate=RATE;mode='loop';status();vid.onended=()=>{if(S[k]===s){mode='still';draw();status()}};
 vid.play().then(()=>{vid.playbackRate=RATE;frame()}).catch(()=>{mode='still';draw()})}
function stopLoop(){if(mode==='loop'){mode='still';if(vid)vid.pause();draw();status()}}
async function send(e){try{const r=await fetch('/click/answer',{method:'POST',body:JSON.stringify(e)});if(!r.ok)throw Error(await r.text());
 if(e.state){$('#saved').textContent='saved ✓';setTimeout(()=>$('#saved').textContent='',900)}}catch(x){$('#saved').textContent='⚠ not saved: '+x.message}}
function set(state,x,y){const s=S[k];U.answers=U.answers||{};const a={state};if(state==='ball')Object.assign(a,{x4k:x,y4k:y});U.answers[s.k]=a;
 send(Object.assign({k:s.k,state,zoom:+view.s.toFixed(3)},state==='ball'?{x4k:+x.toFixed(1),y4k:+y.toFixed(1)}:{}));draw();status();timer=setTimeout(next,state==='ball'?400:150)}
function next(){if(k+1<S.length)show(k+1);else finish()}
function finish(){const left=S.filter(s=>!(U.answers&&U.answers[s.k])).map(s=>s.k+1);stopLoop();
 if(left.length){$('#left').textContent='';show(left[0]-1);$('#saved').textContent='⚠ '+left.length+' without an answer';return}
 $('#done').style.display='flex';$('#left').textContent='The answers are saved. You can close this page.'}
cv.addEventListener('wheel',e=>{e.preventDefault();zoom(Math.exp(-Math.max(-300,Math.min(300,e.deltaMode?e.deltaY*40:e.deltaY))*0.0025),e.offsetX,e.offsetY)},{passive:false});
cv.addEventListener('mousedown',e=>{down={x:e.offsetX,y:e.offsetY,ox:view.ox,oy:view.oy,moved:false}});
cv.addEventListener('mousemove',e=>{mouse=[e.offsetX,e.offsetY];if(!down)return;const dx=e.offsetX-down.x,dy=e.offsetY-down.y;
 if(Math.abs(dx)+Math.abs(dy)>4)down.moved=true;if(down.moved){view.ox=down.ox+dx;view.oy=down.oy+dy;draw()}});
window.addEventListener('mouseup',e=>{const d=down;down=null;if(!d||d.moved||e.target!==cv||e.button!==0)return;
 if(mode==='loop'){stopLoop();return}const[x,y]=toImg(e.offsetX,e.offsetY);if(x<0||y<0||x>W||y>H)return;set('ball',x,y)});
document.querySelectorAll('[data-s]').forEach(b=>b.onclick=()=>{stopLoop();set(b.dataset.s)});
$('#back').onclick=()=>show(k-1,false);$('#next').onclick=()=>next();$('#replay').onclick=()=>playLoop();$('#again').onclick=()=>show(0,false);$('#start').onclick=()=>{$('#intro').style.display='none';show(k)};
window.addEventListener('keydown',e=>{const c=e.key.toLowerCase();if(e.ctrlKey||e.altKey||e.metaKey)return;if($('#intro').style.display==='flex'){if(e.key==='Enter'||c===' ')$('#start').click();e.preventDefault();return}
 if(c==='n')$('[data-s=none]').click();else if(c==='h')$('[data-s=hidden]').click();else if(c==='u')$('[data-s=unsure]').click();
 else if(c==='b'||e.key==='ArrowLeft'||e.key==='Backspace')show(k-1,false);else if(c===' '||e.key==='ArrowRight')next();
 else if(c==='?'){$('#intro').style.display='flex'}else if(c==='r')playLoop();else if(c==='0'){fit();draw()}else if(c==='+'||c==='=')zoom(1.5,mouse[0],mouse[1]);else if(c==='-')zoom(1/1.5,mouse[0],mouse[1]);else return;e.preventDefault()});
window.addEventListener('resize',()=>{fit();draw()});
fetch('/click/data').then(r=>r.json()).then(d=>{S=d.slots;U=d.user||{};const at=S.findIndex(s=>s.k===U.at);
 const first=S.findIndex(s=>!(U.answers&&U.answers[s.k]));if(first<0&&S.length){k=S.length-1;finish();return}
 k=at>=0&&!(U.answers&&U.answers[S[at].k])?at:first;if(!U.answers||!Object.keys(U.answers).length){$('#intro').style.display='flex';fit();status()}else show(k)});
</script></body></html>"""


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    b = sub.add_parser("build"); b.add_argument("list"); b.add_argument("pts"); b.add_argument("out")
    b.add_argument("--n", type=int, default=0); b.add_argument("--repeats", type=int, default=5)
    b.add_argument("--seed", type=int, default=20270106); b.add_argument("--quality", type=int, default=90)
    b.add_argument("--crf", type=int, default=26)
    a = ap.parse_args()
    build(a.list, a.pts, a.out, a.n or None, a.repeats, a.seed, a.quality, a.crf)


if __name__ == "__main__":
    main()
