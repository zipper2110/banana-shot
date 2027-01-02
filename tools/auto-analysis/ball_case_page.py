"""The page of the ball case library (test layer 1a, the raw ball detection): the user looks at each case, sees where
the models see the ball and why a model does not see it, and writes a comment.

The case folder (outside git, for example D:/bananashot-lab/cases/ball/) has one folder for each case:
  <case>/case.json     id, kind, title (one line), description, match, point, video, t0, t1,
                       pictures: [{"t": video s, "file": "pics/0001.jpg"}] (or "clip": mp4 with "times"),
                       truth: [{"t", "x", "y", "seen": "yes" | "partly" | "no"}] (px of a 1920 x 1080 picture)
  <case>/results/<model>.json   model, name ("today's model", "new model"), finds: [{"t", "x", "y", "value"}],
                       state (optional: "all" | "some" | "none"), reason: {"text", "sure" (0..1),
                       "pictures": [{"file", "caption"}]} (files in results/)
The server writes <root>/review.json: {"cases": {"<case>": {"comment", "descriptionWrong", "at"}}, "own": [...]}.
With no state in a result, the page counts the pictures where the ball can be seen: a find within NEAR_PX of the true
place sees it. "all": in each of these pictures; "some"; "none".

Usage:
  python ball_case_page.py serve <root> [--port 8797] [--no-browser]
  python ball_case_page.py single <root> --out <file.html> [--cases a,b] [--every 2] [--width 960]
single makes one HTML file with the data and the pictures in it (each n-th picture, smaller), for sending to a phone:
the file opens in the phone's browser with no server. Comments in that file stay in the phone's browser (it shows
them as text to copy).
The server answers only on this computer (127.0.0.1) and only for the page, the case data and the case pictures.
"""
import argparse, base64, datetime, http.server, io, json, os, re, socket, sys, urllib.parse, webbrowser

NEAR_PX = 8.0          # a find within this distance (px of a 1920 x 1080 picture) of the true place sees the ball
SAME_T = 0.005         # s: a find and a true place belong to the same picture


def load(p, default=None):
    if not os.path.exists(p):
        return default
    return json.load(open(p, encoding="utf-8"))


def state_of(case, res):
    """"all", "some", "none" or None (no true place that can be seen): the pictures where the model sees the ball."""
    if res.get("state") in ("all", "some", "none"):
        return res["state"]
    truth = [p for p in case.get("truth", []) if p.get("seen", "yes") != "no"]
    if not truth:
        return None
    finds = res.get("finds", [])
    seen = 0
    for p in truth:
        if any(abs(f["t"] - p["t"]) < SAME_T and ((f["x"] - p["x"]) ** 2 + (f["y"] - p["y"]) ** 2) ** 0.5 <= NEAR_PX
               for f in finds):
            seen += 1
    return "all" if seen == len(truth) else "none" if seen == 0 else "some"


def read_root(root):
    """The data of all cases: [{case fields, "folder", "results": {model: result with "state"}}] and the models."""
    out, models = [], {}
    for d in sorted(os.listdir(root)):
        f = os.path.join(root, d, "case.json")
        if not os.path.isfile(f):
            continue
        c = load(f)
        c["folder"] = d
        c.setdefault("id", d)
        c["results"] = {}
        rd = os.path.join(root, d, "results")
        for r in sorted(os.listdir(rd)) if os.path.isdir(rd) else []:
            if r.endswith(".json"):
                res = load(os.path.join(rd, r))
                m = res.get("model") or r[:-5]
                res["state"] = state_of(c, res)
                c["results"][m] = res
                models.setdefault(m, res.get("name") or m)
        out.append(c)
    order = sorted(models, key=lambda m: (m != "today", m))          # today's model first
    return out, [{"model": m, "name": models[m]} for m in order]


def safe(root, rel):
    """The file of the case folder for the path rel (only pictures and clips), or None."""
    rel = urllib.parse.unquote(rel).lstrip("/")
    if not re.fullmatch(r"[\w .()-]+/(?:[\w .()-]+/)*[\w .()-]+\.(?:jpg|jpeg|png|mp4)", rel, re.I) or ".." in rel:
        return None
    p = os.path.normpath(os.path.join(root, rel))
    return p if p.startswith(os.path.normpath(root) + os.sep) and os.path.isfile(p) else None


def serve(root, port, browser=True):
    root = os.path.normpath(root)
    rpath = os.path.join(root, "review.json")

    class H(http.server.BaseHTTPRequestHandler):
        def log_message(self, *a):
            pass

        def send(self, code, body, ctype):
            self.send_response(code); self.send_header("Content-Type", ctype); self.send_header("Cache-Control", "no-store")
            self.send_header("Content-Length", str(len(body))); self.end_headers(); self.wfile.write(body)

        def do_GET(self):
            p = self.path.split("?")[0]
            if p in ("/", "/index.html"):
                return self.send(200, PAGE.replace("/*DATA*/null", "null").encode("utf-8"), "text/html; charset=utf-8")
            if p == "/data.json":
                cases, models = read_root(root)
                return self.send(200, json.dumps({"cases": cases, "models": models, "review": load(rpath, {}),
                                                  "nearPx": NEAR_PX}).encode(), "application/json")
            if p.startswith("/files/"):
                f = safe(root, p[len("/files/"):])
                if f:
                    ext = f.rsplit(".", 1)[1].lower()
                    return self.send(200, open(f, "rb").read(), {"mp4": "video/mp4", "png": "image/png"}.get(ext, "image/jpeg"))
            self.send(404, b"not found", "text/plain")

        def do_POST(self):
            if self.path != "/review":
                return self.send(404, b"not found", "text/plain")
            e = json.loads(self.rfile.read(int(self.headers.get("Content-Length", 0))) or b"{}")
            r = load(rpath, {})
            r.setdefault("cases", {}); r.setdefault("own", [])
            now = datetime.datetime.now().isoformat(timespec="seconds")
            if e.get("own"):
                o = {k: str(e["own"].get(k, ""))[:500] for k in ("match", "time", "text")}
                o["at"] = now
                r["own"].append(o)
            else:
                r["cases"][str(e["case"])] = {"comment": str(e.get("comment", ""))[:4000],
                                              "descriptionWrong": bool(e.get("descriptionWrong")), "at": now}
            tmp = rpath + ".tmp"
            json.dump(r, open(tmp, "w", encoding="utf-8"), indent=1, ensure_ascii=False)
            os.replace(tmp, rpath)
            self.send(200, json.dumps(r).encode(), "application/json")

    class Server(http.server.ThreadingHTTPServer):
        allow_reuse_address = False           # on Windows the address reuse lets a second server take a used port

        def server_bind(self):
            if hasattr(socket, "SO_EXCLUSIVEADDRUSE"):
                self.socket.setsockopt(socket.SOL_SOCKET, socket.SO_EXCLUSIVEADDRUSE, 1)
            super().server_bind()

    srv = None
    for p in range(port, port + 20):
        try:
            srv = Server(("127.0.0.1", p), H)
            break
        except OSError:
            print(f"Port {p} is in use. I try port {p + 1}.", flush=True)
    if srv is None:
        sys.exit(f"Ports {port} to {port + 19} are all in use.")
    url = f"http://localhost:{srv.server_address[1]}/"
    print(f"The case page is open at {url}. Your comments go to {rpath}.", flush=True)
    if browser:
        webbrowser.open(url)
    try:
        srv.serve_forever()
    except KeyboardInterrupt:
        pass


def single(root, out, only=None, every=1, width=960):
    """One HTML file with the data and the pictures (as data URLs) in it."""
    import cv2
    cases, models = read_root(root)
    if only:
        cases = [c for c in cases if c["folder"] in only or c["id"] in only]
    files = {}

    def embed(rel, w):
        key = rel
        if key not in files:
            im = cv2.imread(os.path.join(root, rel))
            if im is None:
                return None
            if im.shape[1] > w:
                im = cv2.resize(im, (w, int(im.shape[0] * w / im.shape[1])), interpolation=cv2.INTER_AREA)
            ok, b = cv2.imencode(".jpg", im, [cv2.IMWRITE_JPEG_QUALITY, 72])
            files[key] = "data:image/jpeg;base64," + base64.b64encode(b.tobytes()).decode()
        return key
    for c in cases:
        c["pictures"] = [p for i, p in enumerate(c.get("pictures", [])) if i % every == 0]
        for p in c["pictures"]:
            embed(c["folder"] + "/" + p["file"], width)
        for res in c["results"].values():
            for p in (res.get("reason") or {}).get("pictures", []):
                embed(c["folder"] + "/results/" + p["file"], width)
        c.pop("clip", None)
    data = {"cases": cases, "models": models, "review": {}, "nearPx": NEAR_PX, "files": files, "single": True}
    html = PAGE.replace("/*DATA*/null", json.dumps(data).replace("</", "<\\/"))
    open(out, "w", encoding="utf-8").write(html)
    print(out, round(len(html) / 1e6, 1), "MB,", len(cases), "cases,", len(files), "pictures")


PAGE = r"""<!DOCTYPE html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>Ball cases</title>
<style>
:root{--bg:#15171a;--panel:#1f2226;--line:#33373d;--text:#e8e8e8;--dim:#9aa0a6;--all:#3fb950;--some:#d29922;--none:#f85149;--na:#6e7681}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--text);font:15px/1.4 system-ui,sans-serif}
header{position:sticky;top:0;z-index:5;background:var(--panel);border-bottom:1px solid var(--line);padding:8px 12px;display:flex;flex-wrap:wrap;gap:8px;align-items:center}
header h1{font-size:17px;margin:0 12px 0 0}select,button,input,textarea{font:inherit;color:var(--text);background:#2a2e33;border:1px solid var(--line);border-radius:6px;padding:6px 8px}
button{cursor:pointer}button.on{background:#2f6feb;border-color:#2f6feb}
#list{display:grid;grid-template-columns:repeat(auto-fill,minmax(260px,1fr));gap:10px;padding:12px}
.card{background:var(--panel);border:1px solid var(--line);border-radius:8px;overflow:hidden;cursor:pointer}
.card img{width:100%;aspect-ratio:16/9;object-fit:cover;display:block;background:#000}.card .b{padding:8px}
.kind{font-size:12px;color:var(--dim);text-transform:uppercase;letter-spacing:.04em}.chips{display:flex;flex-wrap:wrap;gap:4px;margin-top:6px}
.chip{font-size:12px;border-radius:10px;padding:2px 8px;border:1px solid var(--line)}
.chip.all{background:#1a3d24;border-color:var(--all)}.chip.some{background:#3d321a;border-color:var(--some)}.chip.none{background:#3d1a1a;border-color:var(--none)}
.changed{outline:2px solid #2f6feb}.note{color:var(--dim);font-size:13px}
#one{display:none;padding:10px 12px;max-width:1200px;margin:0 auto}
.view{display:flex;gap:8px;align-items:flex-start}.view>div{flex:1;min-width:0}#cv{width:100%;display:block;background:#000;border-radius:6px;touch-action:manipulation}
.bar{display:flex;flex-wrap:wrap;gap:6px;align-items:center;margin:8px 0}
.zoom{width:240px;flex:0 0 240px;border:2px solid #555;border-radius:6px;background:#000}
@media (max-width:700px){.view{flex-direction:column}.zoom{width:100%;max-width:320px;flex:none}}
.reason{background:var(--panel);border:1px solid var(--line);border-radius:8px;padding:10px;margin:10px 0}
.rpics{display:flex;gap:8px;overflow-x:auto}.rpics figure{margin:0;flex:0 0 auto;width:min(360px,80vw)}.rpics img{width:100%;border-radius:4px}
.rpics figcaption{font-size:13px;color:var(--dim)}textarea{width:100%;min-height:70px}
@media (max-width:600px){header{position:static}header h1{width:100%}#list{grid-template-columns:1fr 1fr;gap:6px;padding:6px}.card .b{padding:6px;font-size:13px}}
</style></head><body>
<header><h1>Ball cases</h1>
<label>Kind <select id="fKind"></select></label>
<label><span id="fModelLbl">Model</span> <select id="fModel"></select></label>
<label>State <select id="fState"><option value="">any</option><option value="all">sees it in all pictures</option><option value="some">in some pictures</option><option value="none">in no picture</option><option value="na">no result</option></select></label>
<label>Compare with <select id="fCmp"><option value="">none</option></select></label>
<button id="ownBtn">Add my own case</button>
<span class="note" id="count"></span></header>
<div id="list"></div>
<div id="own" style="display:none;padding:12px;max-width:700px">
 <h2>My own case</h2><p class="note">A place where the ball is hard to see. It goes to the list of cases to make.</p>
 <p><input id="oMatch" placeholder="Match (player names)" style="width:100%"></p>
 <p><input id="oTime" placeholder="Time in the video, for example 40:18" style="width:100%"></p>
 <p><textarea id="oText" placeholder="One sentence: what happens"></textarea></p>
 <button id="oSave">Save</button> <button id="oBack">Back</button> <span class="note" id="oMsg"></span>
 <div id="ownList" class="note"></div></div>
<div id="one"></div>
<script>
const EMBED=/*DATA*/null;
let D=null,cur=null,frame=0,playing=false,timer=null,speed=4,showTruth=true,showFind=true,zoomOn=true,model=null;
const $=id=>document.getElementById(id);
const esc=s=>String(s==null?'':s).replace(/[&<>"]/g,c=>({'&':'&amp;','<':'&lt;','>':'&gt;','"':'&quot;'}[c]));
const STATE={all:'sees it in all pictures',some:'in some pictures',none:'in no picture',null:'no true place',na:'no result'};
function hms(t){t=Math.max(0,t);const m=Math.floor(t/60),s=(t-60*m).toFixed(2).padStart(5,'0');return m+':'+s}
function src(c,rel){if(D.files)return D.files[c.folder+'/'+rel]||'';return '/files/'+encodeURIComponent(c.folder)+'/'+rel.split('/').map(encodeURIComponent).join('/')}
function st(c,m){const r=c.results[m];return r?(r.state||'null'):'na'}
async function start(){
  D=EMBED||await (await fetch('/data.json')).json();
  const kinds=[...new Set(D.cases.map(c=>c.kind||'other'))].sort();
  $('fKind').innerHTML='<option value="">all</option>'+kinds.map(k=>`<option>${esc(k)}</option>`).join('');
  const mo=D.models.map(m=>`<option value="${esc(m.model)}">${esc(m.name)}</option>`).join('');
  $('fModel').innerHTML=mo||'<option value="">no model yet</option>';$('fCmp').innerHTML='<option value="">none</option>'+mo;
  model=D.models.length?D.models[0].model:null;
  ['fKind','fModel','fState','fCmp'].forEach(i=>$(i).onchange=()=>{model=$('fModel').value||null;list()});
  $('ownBtn').onclick=showOwn;$('oBack').onclick=()=>{$('own').style.display='none';$('list').style.display=''};$('oSave').onclick=saveOwn;
  window.onhashchange=route;route();
}
function route(){const h=decodeURIComponent(location.hash.slice(1));const c=D.cases.find(x=>x.folder===h);
  stop();if(c)showCase(c);else{$('one').style.display='none';$('own').style.display='none';$('list').style.display='';list()}}
function list(){
  const k=$('fKind').value,s=$('fState').value,cmp=$('fCmp').value;
  let cs=D.cases.filter(c=>(!k||(c.kind||'other')===k)&&(!s||st(c,model)===s));
  if(cmp&&model)cs.sort((a,b)=>(st(b,model)!==st(b,cmp))-(st(a,model)!==st(a,cmp)));
  $('count').textContent=cs.length+' of '+D.cases.length+' cases';
  $('list').innerHTML=cs.map(c=>{const p=(c.pictures||[])[Math.floor((c.pictures||[]).length/2)];
    const chips=D.models.length?D.models.map(m=>{const v=st(c,m.model);return `<span class="chip ${v}">${esc(m.name)}: ${STATE[v]}</span>`}).join(''):'<span class="chip">no model results yet</span>';
    const ch=cmp&&model&&st(c,model)!==st(c,cmp);const rv=(D.review.cases||{})[c.folder];
    return `<div class="card ${ch?'changed':''}" onclick="location.hash='${encodeURIComponent(c.folder)}'">${p?`<img loading="lazy" src="${src(c,p.file)}">`:''}
     <div class="b"><div class="kind">${esc(c.kind||'other')}${ch?' · changed':''}</div><div>${esc(c.title||c.id)}</div>
     <div class="note">${esc(c.match||'')} ${c.point?'· point '+esc(c.point):''} · ${hms(c.t0||0)}${rv?' · 💬 commented':''}</div><div class="chips">${chips}</div></div></div>`}).join('')||'<p class="note" style="padding:12px">No cases here yet.</p>';
}
function showCase(c){
  cur=c;frame=0;$('list').style.display='none';$('own').style.display='none';const o=$('one');o.style.display='block';
  const rv=(D.review.cases||{})[c.folder]||{};const ms=D.models;
  o.innerHTML=`<div class="bar"><button onclick="location.hash=''">◀ All cases</button><span class="kind">${esc(c.kind||'other')}</span></div>
   <h2 style="margin:4px 0">${esc(c.title||c.id)}</h2><div class="note">${esc(c.match||'')} ${c.point?'· point '+esc(c.point):''} · ${hms(c.t0||0)} to ${hms(c.t1||0)}</div>
   <p>${esc(c.description||'')}</p>
   <div class="bar">${ms.length?'Model: '+ms.map(m=>`<button data-m="${esc(m.model)}" class="${m.model===model?'on':''}">${esc(m.name)}</button>`).join(''):'<span class="note">No model result yet: the picture shows only the true place.</span>'}</div>
   <div class="view"><div><canvas id="cv" width="1920" height="1080"></canvas></div><canvas id="zm" class="zoom" width="300" height="300" title="Zoom on the ball (3 times)"></canvas></div>
   <div class="bar"><button id="bPlay">▶ Play</button><button id="bPrev">◀ Picture</button><button id="bNext">Picture ▶</button>
    <select id="bSpeed"><option value="1">normal speed</option><option value="4" selected>slow ×4</option><option value="8">slow ×8</option><option value="16">slow ×16</option></select>
    <button id="bTruth" class="on">Green ring: true place</button><button id="bFind" class="on">Red cross: find of the model</button><button id="bZoom" class="on">Zoom on the ball</button></div>
   <div class="bar"><input type="range" id="bPos" min="0" max="${Math.max(0,(c.pictures||[]).length-1)}" value="0" style="flex:1"><span id="bInfo" class="note"></span></div>
   <div id="reason"></div>
   <div class="reason"><b>Your comment</b><textarea id="cText" placeholder="What do you see?">${esc(rv.comment||'')}</textarea>
    <label><input type="checkbox" id="cWrong" ${rv.descriptionWrong?'checked':''}> The description is wrong</label>
    <div class="bar"><button id="cSave">Save</button><span class="note" id="cMsg">${rv.at?'Saved '+esc(rv.at):''}</span></div></div>`;
  o.querySelectorAll('[data-m]').forEach(b=>b.onclick=()=>{model=b.dataset.m;showCase(c)});
  $('bPlay').onclick=()=>playing?stop():play();$('bPrev').onclick=()=>{stop();go(frame-1)};$('bNext').onclick=()=>{stop();go(frame+1)};
  $('bSpeed').onchange=e=>{speed=+e.target.value;if(playing){stop();play()}};$('bSpeed').value=speed;
  const tg=(id,f)=>$(id).onclick=()=>{f();$(id).classList.toggle('on');draw()};
  tg('bTruth',()=>showTruth=!showTruth);tg('bFind',()=>showFind=!showFind);tg('bZoom',()=>{zoomOn=!zoomOn;$('zm').style.display=zoomOn?'':'none'});
  if(!showTruth)$('bTruth').classList.remove('on');if(!showFind)$('bFind').classList.remove('on');if(!zoomOn){$('bZoom').classList.remove('on');$('zm').style.display='none'}
  $('bPos').oninput=e=>{stop();go(+e.target.value)};$('cSave').onclick=saveComment;
  const r=c.results[model];
  $('reason').innerHTML=r?`<div class="reason"><b>${esc(r.name||model)}: ${STATE[r.state||'null']}</b>
    ${r.reason?`<p>Why: ${esc(r.reason.text)}${r.reason.sure!=null?` <span class="note">(how sure: ${Math.round(100*r.reason.sure)} %)</span>`:''}</p>
    <div class="rpics">${(r.reason.pictures||[]).map(p=>`<figure><img src="${src(c,'results/'+p.file)}"><figcaption>${esc(p.caption||'')}</figcaption></figure>`).join('')}</div>`:'<p class="note">No reason yet.</p>'}</div>`:'';
  imgs=(c.pictures||[]).map(p=>{const i=new Image();i.src=src(c,p.file);return i});go(0);
  if(imgs[0])imgs[0].onload=()=>draw();
}
let imgs=[];
function go(i){const n=imgs.length;if(!n)return;frame=(i+n)%n;$('bPos').value=frame;draw()}
function play(){playing=true;$('bPlay').textContent='❚❚ Pause';const p=cur.pictures,dt=p.length>1?(p[p.length-1].t-p[0].t)/(p.length-1):1/60;
  timer=setInterval(()=>go(frame+1),Math.max(16,1000*dt*speed))}
function stop(){playing=false;clearInterval(timer);const b=$('bPlay');if(b)b.textContent='▶ Play'}
function at(list,t){return (list||[]).filter(p=>Math.abs(p.t-t)<0.005)}
function draw(){
  const cv=$('cv');if(!cv||!imgs.length)return;const g=cv.getContext('2d'),im=imgs[frame],p=cur.pictures[frame];
  g.fillStyle='#000';g.fillRect(0,0,1920,1080);if(im.complete&&im.naturalWidth)g.drawImage(im,0,0,1920,1080);
  const tr=at(cur.truth,p.t),r=cur.results[model],fs=r?at(r.finds,p.t):[];
  if(showTruth)tr.forEach(q=>{g.strokeStyle=q.seen==='no'?'#7ee787aa':'#3fb950';g.lineWidth=4;g.setLineDash(q.seen==='yes'?[]:[10,8]);g.beginPath();g.arc(q.x,q.y,22,0,7);g.stroke();g.setLineDash([])});
  if(showFind)fs.forEach(f=>{g.strokeStyle='#ff4d4d';g.lineWidth=4;g.beginPath();g.moveTo(f.x-16,f.y-16);g.lineTo(f.x+16,f.y+16);g.moveTo(f.x+16,f.y-16);g.lineTo(f.x-16,f.y+16);g.stroke();
    if(f.value!=null){g.font='bold 30px system-ui';g.lineWidth=6;g.strokeStyle='#000';g.strokeText(f.value.toFixed(2),f.x+22,f.y-20);g.fillStyle='#ff4d4d';g.fillText(f.value.toFixed(2),f.x+22,f.y-20)}});
  const seen=tr.length?({yes:'the ball can be seen',partly:'the ball can be seen in part',no:'the ball cannot be seen'}[tr[0].seen||'yes']):'no true place';
  $('bInfo').textContent=`${hms(p.t)} · picture ${frame+1} of ${imgs.length} · ${seen}`+(r?` · ${fs.length?'the model finds a ball':'no find of the model'}`:'');
  const z=$('zm'),zg=z.getContext('2d'),c=tr[0]||fs[0];
  if(zoomOn&&c&&c.x>0&&im.complete){const s=50,k=300/(2*s);zg.fillStyle='#000';zg.fillRect(0,0,300,300);zg.drawImage(im,(c.x-s)*im.naturalWidth/1920,(c.y-s)*im.naturalHeight/1080,2*s*im.naturalWidth/1920,2*s*im.naturalHeight/1080,0,0,300,300);
    const P=q=>[(q.x-c.x+s)*k,(q.y-c.y+s)*k];zg.lineWidth=2;
    if(showTruth)tr.forEach(q=>{const[x,y]=P(q);zg.strokeStyle='#3fb950';zg.beginPath();zg.arc(x,y,18,0,7);zg.stroke()});
    if(showFind)fs.forEach(f=>{const[x,y]=P(f);zg.strokeStyle='#ff4d4d';zg.beginPath();zg.moveTo(x-9,y-9);zg.lineTo(x+9,y+9);zg.moveTo(x+9,y-9);zg.lineTo(x-9,y+9);zg.stroke()});
    z.style.display=''}else if(zoomOn){zg.fillStyle='#000';zg.fillRect(0,0,300,300);zg.fillStyle='#9aa0a6';zg.font='16px system-ui';zg.fillText('no ball place in this picture',40,150);z.style.display=''}else z.style.display='none';
}
async function post(body){if(D.single){const k='ballcases';const a=JSON.parse(localStorage[k]||'[]');a.push(body);localStorage[k]=JSON.stringify(a);return null}
  const r=await fetch('/review',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});return r.json()}
async function saveComment(){const b={case:cur.folder,comment:$('cText').value,descriptionWrong:$('cWrong').checked};const r=await post(b);
  if(r){D.review=r;$('cMsg').textContent='Saved'}else $('cMsg').textContent='Saved in this browser. Copy it to send: '+JSON.stringify(b)}
function showOwn(){$('list').style.display='none';$('one').style.display='none';$('own').style.display='';
  $('ownList').innerHTML=((D.review.own)||[]).map(o=>`<p>${esc(o.match)} · ${esc(o.time)}: ${esc(o.text)}</p>`).join('')}
async function saveOwn(){const o={match:$('oMatch').value,time:$('oTime').value,text:$('oText').value};if(!o.text.trim()){$('oMsg').textContent='Write one sentence first.';return}
  const r=await post({own:o});if(r){D.review=r;$('oMsg').textContent='Saved';showOwn()}else $('oMsg').textContent='Saved in this browser. Copy it to send: '+JSON.stringify(o)}
document.addEventListener('keydown',e=>{if(!cur||$('one').style.display==='none'||/TEXTAREA|INPUT/.test(e.target.tagName))return;
  if(e.key==='ArrowRight'){stop();go(frame+1)}else if(e.key==='ArrowLeft'){stop();go(frame-1)}else if(e.key===' '){e.preventDefault();playing?stop():play()}});
start();
</script></body></html>
"""


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = ap.add_subparsers(dest="cmd", required=True)
    s = sub.add_parser("serve"); s.add_argument("root"); s.add_argument("--port", type=int, default=8797); s.add_argument("--no-browser", action="store_true")
    g = sub.add_parser("single"); g.add_argument("root"); g.add_argument("--out", required=True); g.add_argument("--cases", default="")
    g.add_argument("--every", type=int, default=1); g.add_argument("--width", type=int, default=960)
    a = ap.parse_args()
    if a.cmd == "serve":
        serve(a.root, a.port, not a.no_browser)
    else:
        single(a.root, a.out, [x for x in a.cases.split(",") if x] or None, a.every, a.width)


if __name__ == "__main__":
    main()
