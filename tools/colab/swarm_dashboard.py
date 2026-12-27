#!/usr/bin/env python3
"""
BaseNexus V17 Continuous Colab Lab V2 Dashboard (stdlib only, binds 0.0.0.0:8788).
- Reads Colab connection info from tools/colab/.colab_conn.json (never leaked to HTML/JS!).
- Live polling of status.json, board.jsonl, director_chat.jsonl, previews/, uploads/, and artifact text.
- Interactive Director <-> director-liaison chat with:
    * Full untruncated display (enlarged resizable scroll area + word-wrap)
    * File & photo attachments (<=4 MB each, up to 4 files, inline image previews)
    * Optional URL field (liaison fetches web text cleanly on Colab)
"""
import json, os, re, time, base64, uuid, urllib.request, urllib.error
from datetime import datetime, timezone
from http.server import ThreadingHTTPServer, BaseHTTPRequestHandler
from urllib.parse import urlparse, parse_qs

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
CONN_FILE = os.path.join(BASE_DIR, ".colab_conn.json")
CACHE_DIR = os.path.join(BASE_DIR, ".cache")
os.makedirs(CACHE_DIR, exist_ok=True)

MAX_POST_BYTES = 6 * 1024 * 1024
MAX_FILE_BYTES = 4 * 1024 * 1024
MAX_FILES = 4

HTML = r"""<!DOCTYPE html>
<html lang="ru">
<head>
<meta charset="utf-8"/>
<meta name="viewport" content="width=device-width,initial-scale=1"/>
<title>BaseNexus V17 — Continuous Colab Lab V2</title>
<style>
  :root{--bg:#080d13;--panel:#0f1722;--card:#121d2b;--border:#1d3247;--cyan:#2ee6ff;--amber:#ffb020;--green:#35e08a;--red:#ff5252;--txt:#dce9f5;--dim:#7b96b0;}
  *{box-sizing:border-box;font-family:ui-monospace,SFMono-Regular,Consolas,monospace;}
  body{margin:0;background:var(--bg);color:var(--txt);padding:14px;}
  .top{display:flex;flex-wrap:wrap;gap:10px;align-items:center;justify-content:space-between;background:var(--panel);border:1px solid var(--border);border-radius:10px;padding:12px 16px;margin-bottom:12px;}
  h1{margin:0;font-size:16px;color:var(--cyan);display:flex;align-items:center;gap:8px;}
  .dot{width:9px;height:9px;border-radius:50%;background:var(--green);box-shadow:0 0 8px var(--green);display:inline-block;animation:pulse 1.6s infinite;}
  @keyframes pulse{0%,100%{opacity:1}50%{opacity:.35}}
  .pills{display:flex;gap:7px;flex-wrap:wrap;}
  .pill{font-size:11px;padding:4px 9px;border-radius:999px;background:#132333;border:1px solid var(--border);color:var(--dim);}
  .pill.ok{color:var(--green);border-color:#1f5e42;}
  .pill.warn{color:var(--amber);border-color:#664916;}
  .pill.cy{color:var(--cyan);border-color:#175061;}
  .banner{display:none;margin-bottom:12px;padding:9px 13px;border-radius:8px;border:1px solid #664916;background:#22190b;color:var(--amber);font-size:12px;}
  .agents{display:grid;grid-template-columns:repeat(auto-fit,minmax(210px,1fr));gap:9px;margin-bottom:12px;}
  .card{background:var(--panel);border:1px solid var(--border);border-radius:9px;padding:10px;}
  .card.working{border-color:var(--cyan);box-shadow:0 0 12px rgba(46,230,255,.16);}
  .card.done{border-color:#205a40;}
  .card.error{border-color:#6e2424;}
  .row{display:flex;justify-content:space-between;align-items:center;margin-bottom:4px;}
  .aname{font-weight:700;color:#fff;font-size:13px;}
  .st{font-size:10px;padding:2px 6px;border-radius:5px;text-transform:uppercase;}
  .s-waiting{background:#182433;color:var(--dim);}
  .s-working{background:#0f3442;color:var(--cyan);}
  .s-done{background:#113624;color:var(--green);}
  .s-error{background:#3e1717;color:var(--red);}
  .atask{font-size:11px;color:var(--dim);min-height:28px;line-height:1.35;}
  .layout{display:grid;grid-template-columns:1.25fr 1fr;gap:12px;margin-bottom:12px;}
  @media(max-width:1020px){.layout{grid-template-columns:1fr;}}
  .panel{background:var(--panel);border:1px solid var(--border);border-radius:10px;padding:12px;}
  .panel h2{margin:0 0 8px 0;font-size:13px;color:var(--cyan);display:flex;justify-content:space-between;}
  .scroll{max-height:420px;overflow:auto;display:flex;flex-direction:column;gap:8px;padding-right:4px;}
  #chat{min-height:300px;max-height:540px;resize:vertical;border:1px solid #162638;border-radius:8px;padding:8px;background:#0a1017;}
  .msg{background:#0b1219;border:1px solid #162638;border-left:3px solid var(--cyan);border-radius:6px;padding:9px 11px;font-size:12px;line-height:1.5;white-space:pre-wrap;overflow-wrap:anywhere;word-break:break-word;max-height:none;}
  .msg.user{border-left-color:var(--amber);background:#16140c;}
  .msg.liaison{border-left-color:var(--green);background:#0c1714;}
  .meta{color:var(--amber);font-size:10.5px;margin-bottom:4px;}
  .att-row{display:flex;flex-wrap:wrap;gap:6px;margin-top:6px;}
  .att-chip{display:inline-block;padding:3px 8px;border-radius:6px;background:#132333;border:1px solid var(--border);color:var(--cyan);font-size:11px;text-decoration:none;max-width:100%;overflow-wrap:anywhere;}
  .att-img{display:block;max-width:220px;max-height:220px;border-radius:6px;margin-top:6px;cursor:pointer;border:1px solid var(--border);}
  textarea{width:100%;height:76px;background:#0a1118;color:var(--txt);border:1px solid var(--border);border-radius:7px;padding:8px;font-size:12px;resize:vertical;margin-top:8px;}
  input[type=url]{width:100%;background:#0a1118;color:var(--txt);border:1px solid var(--border);border-radius:7px;padding:6px 8px;font-size:11.5px;margin-top:6px;}
  .filebar{display:flex;flex-wrap:wrap;gap:8px;align-items:center;margin-top:6px;font-size:11px;color:var(--dim);}
  .filebar input[type=file]{color:var(--txt);font-size:11px;max-width:100%;}
  .btns{display:flex;gap:8px;margin-top:8px;flex-wrap:wrap;}
  button{border:1px solid var(--border);border-radius:7px;padding:7px 12px;cursor:pointer;font-size:12px;font-weight:700;}
  .b-chat{background:#123344;color:var(--cyan);border-color:#1f647d;}
  .b-disp{background:#153d28;color:var(--green);border-color:#26734b;}
  .b-chat:hover,.b-disp:hover{filter:brightness(1.2);}
  .gallery{display:grid;grid-template-columns:repeat(auto-fit,minmax(210px,1fr));gap:9px;}
  .prev{background:#0b1219;border:1px solid var(--border);border-radius:8px;overflow:hidden;}
  .prev img{width:100%;display:block;cursor:pointer;}
  .prev div{padding:5px 7px;font-size:10.5px;color:var(--dim);}
  .artlist{max-height:240px;overflow:auto;display:flex;flex-direction:column;gap:3px;}
  .artbtn{text-align:left;background:#0b1219;color:var(--txt);border:1px solid #162638;padding:4px 8px;font-size:11px;font-weight:400;border-radius:5px;}
  .artbtn:hover{border-color:var(--cyan);color:var(--cyan);}
  pre#viewer{background:#070b10;border:1px solid var(--border);border-radius:8px;padding:10px;max-height:360px;overflow:auto;font-size:11px;white-space:pre-wrap;display:none;margin-top:10px;}
</style>
</head>
<body>
  <div class="top">
    <div>
      <h1><span class="dot" id="dot"></span> BASE NEXUS V17 — CONTINUOUS COLAB LAB V2</h1>
      <div id="sub" style="font-size:11.5px;color:var(--dim);margin-top:3px;">Подключение к Colab T4...</div>
    </div>
    <div class="pills">
      <span id="cycle" class="pill cy">Цикл #—</span>
      <span id="repo" class="pill">Файлов проекта (RO): —</span>
      <span id="gpu" class="pill">GPU: —</span>
      <span id="tok" class="pill">Токен: —</span>
      <span id="conn" class="pill ok">LIVE</span>
    </div>
  </div>
  <div id="banner" class="banner"></div>
  <div id="agents" class="agents"></div>

  <div class="layout">
    <div class="panel">
      <h2><span>Диалог с приёмщиком (director-liaison)</span><span style="color:var(--dim);font-weight:400;" id="qinfo">Очередь: 0 | Готово: 0</span></h2>
      <div id="chat" class="scroll"></div>
      <textarea id="inp" placeholder="Напиши свою идею или правку на русском... Можно прикрепить фото, файлы (.txt/.md/.json/.java/.log/.py) и ссылку ниже."></textarea>
      <input id="linkInp" type="url" placeholder="Ссылка (опционально: GitHub, Modrinth, документация, сайт...)"/>
      <div class="filebar">
        <label>Файлы / фото (до 4 шт., ≤4 МБ):</label>
        <input id="fileInp" type="file" multiple accept="image/*,.txt,.md,.json,.java,.log,.cfg,.toml,.py"/>
        <span id="chipList" class="att-row"></span>
      </div>
      <div class="btns">
        <button class="b-chat" onclick="sendMsg('chat')">Обсудить с приёмщиком</button>
        <button class="b-disp" onclick="sendMsg('dispatch')">Утвердить и в работу рою</button>
        <span id="sendst" style="font-size:11px;color:var(--amber);align-self:center;"></span>
      </div>
    </div>
    <div class="panel">
      <h2><span>Доска Swarm (board.jsonl)</span><span style="color:var(--dim);font-weight:400;" id="hb">heartbeat: —</span></h2>
      <div id="board" class="scroll"></div>
    </div>
  </div>

  <div class="layout">
    <div class="panel">
      <h2>Превью моделей, скинов и плана Site-01 (128×128)</h2>
      <div id="gallery" class="gallery"></div>
    </div>
    <div class="panel">
      <h2><span>Собранные артефакты (кликни чтобы открыть)</span><span id="artcnt" style="color:var(--dim);font-weight:400;">0</span></h2>
      <div id="artifacts" class="artlist"></div>
      <pre id="viewer"></pre>
    </div>
  </div>

<script>
const esc = s => String(s||'').replace(/&/g,'&amp;').replace(/</g,'&lt;').replace(/>/g,'&gt;').replace(/"/g,'&quot;');
const fileInp = document.getElementById('fileInp');
fileInp.addEventListener('change', () => {
  const chips = document.getElementById('chipList');
  const files = Array.from(fileInp.files || []).slice(0, 4);
  chips.innerHTML = files.map(f => `<span class="att-chip">📎 ${esc(f.name)} (${Math.max(1,Math.round(f.size/1024))} KB)</span>`).join('');
});
function readB64(file){
  return new Promise((res, rej) => {
    const fr = new FileReader();
    fr.onload = () => {
      const s = String(fr.result || '');
      const i = s.indexOf(',');
      res(i >= 0 ? s.slice(i + 1) : s);
    };
    fr.onerror = () => rej(fr.error);
    fr.readAsDataURL(file);
  });
}
async function sendMsg(mode){
  const el = document.getElementById('inp');
  const lk = document.getElementById('linkInp');
  let txt = el.value.trim();
  const url = lk.value.trim();
  const files = Array.from(fileInp.files || []).slice(0, 4);
  if(!txt && !url && !files.length && mode !== 'dispatch') return;
  const st = document.getElementById('sendst');
  if(!txt && !url && !files.length && mode === 'dispatch'){
    txt = '[AUTO-DISPATCH] Утверждаю всё, что мы согласовали в диалоге выше. Собери структурированное ТЗ из последних сообщений и передай рою в работу.';
  }
  for(const f of files){
    if(f.size > 4*1024*1024){ st.textContent = `Файл ${f.name} больше 4 МБ!`; return; }
  }
  st.textContent = 'Отправка в Colab...';
  try{
    const attachments = [];
    for(const f of files){
      attachments.push({name: f.name, mime: f.type || 'application/octet-stream', b64: await readB64(f)});
    }
    const r = await fetch(mode === 'dispatch' ? '/api/dispatch' : '/api/chat', {
      method:'POST', headers:{'Content-Type':'application/json'},
      body: JSON.stringify({text: txt, url: url, attachments: attachments})
    });
    const d = await r.json();
    if(d.ok){
      el.value=''; lk.value=''; fileInp.value=''; document.getElementById('chipList').innerHTML='';
      st.textContent = mode==='dispatch' ? 'Отправлено рою!' : 'Отправлено приёмщику!';
    } else {
      st.textContent = 'Ошибка: ' + (d.error||'unknown');
    }
    setTimeout(()=>{st.textContent=''; refresh();}, 1200);
  }catch(e){ st.textContent = 'Ошибка сети / размера / токена'; }
}
async function openArt(path){
  const v = document.getElementById('viewer');
  v.style.display='block'; v.textContent='Загрузка ' + path + '...';
  try{
    const r = await fetch('/api/artifact?path=' + encodeURIComponent(path));
    v.textContent = await r.text();
  }catch(e){ v.textContent='Ошибка загрузки: '+e; }
}
function renderMsgAttachments(m){
  let html = '';
  if(m.url){
    const safeUrl = esc(m.url);
    if(/^https?:\/\//i.test(m.url)){
      html += `<div class="att-row"><a class="att-chip" href="${safeUrl}" target="_blank" rel="noopener">🔗 ${safeUrl}</a></div>`;
    }
  }
  const atts = m.attachments || [];
  if(atts.length){
    html += '<div class="att-row">';
    for(const a of atts){
      const fn = a.saved || a.name || '';
      const src = '/api/upload/' + encodeURIComponent(fn);
      const isImg = (a.mime||'').startsWith('image/') || /\.(png|jpg|jpeg|webp|gif)$/i.test(fn);
      if(isImg){
        html += `<div><img class="att-img" src="${src}" onclick="window.open(this.src)" title="${esc(a.name||fn)}"/><a class="att-chip" href="${src}" target="_blank">🖼 ${esc(a.name||fn)}</a></div>`;
      } else {
        html += `<a class="att-chip" href="${src}" target="_blank">📄 ${esc(a.name||fn)} (${Math.max(1,Math.round((a.size||0)/1024))} KB)</a>`;
      }
    }
    html += '</div>';
  }
  return html;
}
async function refresh(){
  try{
    const r = await fetch('/api/state');
    const d = await r.json();
    const st = d.status || {};
    const banner = document.getElementById('banner');
    const conn = document.getElementById('conn');
    const dot = document.getElementById('dot');
    if(d.cached){
      conn.textContent='CACHED'; conn.className='pill warn';
      dot.style.background='#ffb020'; dot.style.boxShadow='0 0 8px #ffb020';
      banner.style.display='block';
      banner.textContent = d.note || 'Показан кеш — Colab продолжает работать в фоне; токен обновится автоматически в ~20:08.';
    } else {
      conn.textContent='LIVE'; conn.className='pill ok';
      dot.style.background='#35e08a'; dot.style.boxShadow='0 0 8px #35e08a';
      banner.style.display='none';
    }
    document.getElementById('sub').textContent = `${st.phase || 'init'} — модель: ${st.llm_model || 'загрузка...'} — аптайм: ${st.uptime_sec || 0}s`;
    document.getElementById('cycle').textContent = `Цикл #${st.cycle || 0}`;
    document.getElementById('repo').textContent = `Файлов проекта (RO): ${st.repo_files_indexed || 0}`;
    document.getElementById('gpu').textContent = `GPU: ${st.gpu || 'T4'}`;
    document.getElementById('tok').textContent = `Токен: ${d.token_ttl || '—'}`;
    document.getElementById('hb').textContent = `heartbeat: ${st.last_heartbeat_utc || st.updated_utc || '—'}`;
    document.getElementById('qinfo').textContent = `Очередь: ${st.queued_tasks || 0} | Готово: ${st.completed_tasks || 0}`;
    document.getElementById('agents').innerHTML = (st.agents||[]).map(a => `
      <div class="card ${a.state}">
        <div class="row"><span class="aname">${esc(a.name)}</span><span class="st s-${a.state}">${esc(a.state)}</span></div>
        <div style="font-size:10.5px;color:var(--cyan);margin-bottom:3px;">${esc(a.role)}</div>
        <div class="atask">${esc(a.task)}</div>
      </div>`).join('');
    const b = document.getElementById('board');
    const bStick = b.scrollHeight - b.scrollTop - b.clientHeight < 90;
    b.innerHTML = (d.board||[]).slice(-50).map(m => `<div class="msg"><div class="meta">#${m.seq} • ${esc(m.ts)} • ${esc(m.agent)} (${esc(m.role)})</div>${esc(m.text)}</div>`).join('');
    if(bStick) b.scrollTop = b.scrollHeight;

    const c = document.getElementById('chat');
    const cStick = c.scrollHeight - c.scrollTop - c.clientHeight < 120;
    const chatArr = d.chat || [];
    c.innerHTML = chatArr.length ? chatArr.map(m => `<div class="msg ${m.sender==='director'?'user':'liaison'}"><div class="meta">${m.sender==='director'?'ДИРЕКТОР':'ПРИЁМЩИК (director-liaison)'} • ${esc(m.ts)} ${m.mode?'['+esc(m.mode)+']':''}</div>${esc(m.text)}${renderMsgAttachments(m)}</div>`).join('') : '<div style="color:var(--dim);font-size:11.5px;">Напиши первую идею — можно прикрепить фото, файлы и ссылку!</div>';
    if(cStick) c.scrollTop = c.scrollHeight;

    document.getElementById('gallery').innerHTML = (st.previews||[]).map(p => `<div class="prev"><img src="/api/preview/${encodeURIComponent(p)}?t=${Math.floor(Date.now()/15000)}" onclick="window.open(this.src)"/><div title="${esc(p)}">${esc(p)}</div></div>`).join('');
    const arts = st.artifacts || [];
    document.getElementById('artcnt').textContent = arts.length;
    document.getElementById('artifacts').innerHTML = arts.map(a => `<button class="artbtn" onclick="openArt('${esc(a)}')">${esc(a)}</button>`).join('');
  }catch(e){}
}
refresh(); setInterval(refresh, 3500);
</script>
</body></html>
"""

def load_conn():
    try:
        with open(CONN_FILE, encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return {}

def token_ttl_str(cfg):
    exp = cfg.get("expireTime", "")
    if not exp:
        return "неизв."
    try:
        dt = datetime.fromisoformat(exp.replace("Z", "+00:00"))
        sec = int((dt - datetime.now(timezone.utc)).total_seconds())
        return "истёк (кеш)" if sec <= 0 else f"{sec//60}м {sec%60}с"
    except Exception:
        return "—"

def fetch_colab(rel_path):
    cfg = load_conn()
    url, tok = cfg.get("url", "").rstrip("/"), cfg.get("token", "")
    if not url or not tok:
        raise RuntimeError("Missing .colab_conn.json")
    req = urllib.request.Request(
        f"{url}/files/{rel_path.lstrip('/')}",
        headers={"X-Colab-Runtime-Proxy-Token": tok},
    )
    with urllib.request.urlopen(req, timeout=20) as resp:
        return resp.read()

def put_colab_json(rel_path, obj):
    cfg = load_conn()
    url, tok = cfg.get("url", "").rstrip("/"), cfg.get("token", "")
    payload = json.dumps(obj).encode("utf-8")
    req = urllib.request.Request(
        f"{url}/api/contents/{rel_path.lstrip('/')}",
        data=payload,
        method="PUT",
        headers={"X-Colab-Runtime-Proxy-Token": tok, "Content-Type": "application/json"},
    )
    with urllib.request.urlopen(req, timeout=30) as resp:
        return resp.status

def ensure_uploads_dir():
    try:
        put_colab_json("content/colab_swarm/uploads", {"type": "directory"})
    except Exception:
        pass

def put_colab_text(rel_path, text_content):
    return put_colab_json(rel_path, {"type": "file", "format": "text", "content": text_content})

def put_colab_binary(rel_path, raw_bytes):
    return put_colab_json(rel_path, {
        "type": "file",
        "format": "base64",
        "content": base64.b64encode(raw_bytes).decode("ascii"),
    })

def sanitize_name(name):
    base = os.path.basename(name or "file.bin")
    cleaned = re.sub(r"[^a-zA-Z0-9._-]+", "_", base).strip("._")
    return cleaned[:64] or "file.bin"

def save_cache(name, raw):
    with open(os.path.join(CACHE_DIR, name), "wb") as f:
        f.write(raw)

def read_cache(name):
    p = os.path.join(CACHE_DIR, name)
    return open(p, "rb").read() if os.path.exists(p) else None

def append_director_inbox(mode, text, url_val="", raw_attachments=None):
    mid = str(uuid.uuid4())[:8]
    saved_atts = []
    if raw_attachments:
        ensure_uploads_dir()
        for a in raw_attachments[:MAX_FILES]:
            name = sanitize_name(a.get("name", "file"))
            mime = str(a.get("mime", "application/octet-stream"))[:80]
            b64 = str(a.get("b64", ""))
            raw = base64.b64decode(b64)
            if len(raw) > MAX_FILE_BYTES:
                raise ValueError(f"Файл {name} превышает 4 МБ")
            saved_name = f"{mid}_{name}"
            save_cache(f"up_{saved_name}", raw)
            put_colab_binary(f"content/colab_swarm/uploads/{saved_name}", raw)
            saved_atts.append({"saved": saved_name, "name": name, "mime": mime, "size": len(raw)})

    try:
        old = fetch_colab("content/colab_swarm/director_inbox.jsonl").decode("utf-8", errors="replace")
    except urllib.error.HTTPError as e:
        if e.code == 404:
            old = ""
        else:
            raise
    entry = {
        "id": mid,
        "ts": datetime.now(timezone.utc).strftime("%H:%M:%S"),
        "mode": mode,
        "text": text,
        "url": url_val,
        "attachments": saved_atts,
    }
    new_raw = (old.rstrip("\n") + "\n" if old.strip() else "") + json.dumps(entry, ensure_ascii=False) + "\n"
    put_colab_text("content/colab_swarm/director_inbox.jsonl", new_raw)
    chat_cache = read_cache("director_chat.jsonl") or b""
    disp_entry = {"sender": "director", "ts": entry["ts"], "mode": mode, "text": text, "url": url_val, "attachments": saved_atts}
    save_cache("director_chat.jsonl", chat_cache + (json.dumps(disp_entry, ensure_ascii=False) + "\n").encode("utf-8"))
    return entry

def parse_jsonl(raw):
    out = []
    for line in (raw or b"").decode("utf-8", errors="replace").splitlines():
        line = line.strip()
        if not line: continue
        try: out.append(json.loads(line))
        except Exception: pass
    return out

def get_state():
    cfg = load_conn()
    cached = False; note = ""
    try:
        st_raw = fetch_colab("content/colab_swarm/status.json")
        save_cache("status.json", st_raw)
        status = json.loads(st_raw.decode("utf-8", errors="replace"))
    except Exception as e:
        cached = True
        note = f"Связь на кеше ({type(e).__name__}) — Colab работает в фоне автономно; токен обновится автоматически в ~20:08."
        cr = read_cache("status.json")
        status = json.loads(cr.decode("utf-8", errors="replace")) if cr else {"phase": "Ожидание", "agents": []}
    try:
        bd_raw = fetch_colab("content/colab_swarm/board.jsonl")
        save_cache("board.jsonl", bd_raw)
    except Exception:
        bd_raw = read_cache("board.jsonl")
    try:
        ch_raw = fetch_colab("content/colab_swarm/director_chat.jsonl")
        save_cache("director_chat.jsonl", ch_raw)
    except Exception:
        ch_raw = read_cache("director_chat.jsonl")
    try:
        vs_raw = fetch_colab("content/colab_swarm/vision_status.json")
        save_cache("vision_status.json", vs_raw)
        v_agent = json.loads(vs_raw.decode("utf-8", errors="replace"))
        if isinstance(v_agent, dict) and v_agent.get("name"):
            ag = status.setdefault("agents", [])
            if not any(a.get("name") == v_agent["name"] for a in ag):
                ag.append(v_agent)
    except Exception:
        vr = read_cache("vision_status.json")
        if vr:
            try:
                v_agent = json.loads(vr.decode("utf-8", errors="replace"))
                ag = status.setdefault("agents", [])
                if not any(a.get("name") == v_agent.get("name") for a in ag):
                    ag.append(v_agent)
            except Exception:
                pass
    return {
        "status": status,
        "board": parse_jsonl(bd_raw),
        "chat": parse_jsonl(ch_raw),
        "cached": cached,
        "note": note,
        "token_ttl": token_ttl_str(cfg),
    }

def guess_mime(fn):
    low = fn.lower()
    if low.endswith(".png"): return "image/png"
    if low.endswith((".jpg", ".jpeg")): return "image/jpeg"
    if low.endswith(".webp"): return "image/webp"
    if low.endswith(".gif"): return "image/gif"
    if low.endswith((".txt", ".md", ".log", ".json", ".java", ".py", ".toml", ".cfg")): return "text/plain; charset=utf-8"
    return "application/octet-stream"

class Handler(BaseHTTPRequestHandler):
    def log_message(self, fmt, *args): pass
    def _send_json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    def do_GET(self):
        parsed = urlparse(self.path)
        p = parsed.path
        if p == "/":
            body = HTML.encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return
        if p == "/api/state":
            self._send_json(200, get_state()); return
        if p == "/api/artifact":
            qs = parse_qs(parsed.query)
            rel = (qs.get("path", [""])[0] or "").replace("\\", "/").lstrip("/")
            if not rel or ".." in rel:
                self.send_error(400); return
            try:
                raw = fetch_colab(f"content/colab_swarm/out/{rel}")
                self.send_response(200)
                self.send_header("Content-Type", "text/plain; charset=utf-8")
                self.send_header("Content-Length", str(len(raw)))
                self.end_headers()
                self.wfile.write(raw[:300_000])
            except Exception as e:
                self.send_response(502)
                msg = f"Cannot fetch artifact: {e}".encode("utf-8")
                self.send_header("Content-Type", "text/plain; charset=utf-8")
                self.send_header("Content-Length", str(len(msg)))
                self.end_headers()
                self.wfile.write(msg)
            return
        if p.startswith("/api/preview/"):
            fname = os.path.basename(p[len("/api/preview/"):])
            if not fname.endswith((".png", ".jpg", ".jpeg", ".webp")):
                self.send_error(403); return
            try:
                raw = fetch_colab(f"content/colab_swarm/previews/{fname}")
                save_cache(f"prev_{fname}", raw)
            except Exception:
                raw = read_cache(f"prev_{fname}")
            if not raw:
                self.send_error(404); return
            self.send_response(200)
            self.send_header("Content-Type", guess_mime(fname))
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)
            return
        if p.startswith("/api/upload/"):
            fname = os.path.basename(p[len("/api/upload/"):])
            if not fname or ".." in fname:
                self.send_error(400); return
            try:
                raw = fetch_colab(f"content/colab_swarm/uploads/{fname}")
                save_cache(f"up_{fname}", raw)
            except Exception:
                raw = read_cache(f"up_{fname}")
            if not raw:
                self.send_error(404); return
            self.send_response(200)
            self.send_header("Content-Type", guess_mime(fname))
            self.send_header("Content-Length", str(len(raw)))
            self.end_headers()
            self.wfile.write(raw)
            return
        self.send_error(404)
    def do_POST(self):
        p = urlparse(self.path).path
        if p in ("/api/chat", "/api/dispatch"):
            ln = int(self.headers.get("Content-Length", "0"))
            if ln > MAX_POST_BYTES:
                self._send_json(413, {"ok": False, "error": "Суммарный размер запроса > 6 МБ"}); return
            raw = self.rfile.read(ln)
            try:
                data = json.loads(raw.decode("utf-8"))
                txt = str(data.get("text", "")).strip()
                url_val = str(data.get("url", "")).strip()
                atts = data.get("attachments") or []
                if not txt and not url_val and not atts:
                    self._send_json(400, {"ok": False, "error": "empty"}); return
                mode = "dispatch" if p == "/api/dispatch" else "chat"
                entry = append_director_inbox(mode, txt, url_val, atts)
                self._send_json(200, {"ok": True, "entry": entry})
            except Exception as e:
                self._send_json(502, {"ok": False, "error": str(e)})
            return
        self.send_error(404)

if __name__ == "__main__":
    port = int(os.environ.get("SWARM_PORT", "8788"))
    srv = ThreadingHTTPServer(("0.0.0.0", port), Handler)
    print(f"SWARM_DASHBOARD_V2_READY http://127.0.0.1:{port}", flush=True)
    srv.serve_forever()
