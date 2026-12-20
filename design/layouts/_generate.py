#!/usr/bin/env python3
"""
Four structurally different layouts, all in the Glass visual language (see ../directions).

  python3 design/layouts/_generate.py              -> design/layouts/0N-*.html
  python3 design/layouts/_generate.py --canvas D   -> also D/project/layout-*.dc.html + boards.json (for the canvas)
"""
import importlib.util, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("directions", os.path.join(HERE, "..", "directions", "_generate.py"))
D = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(D)
art, icon, MOVIES, CHANNELS, CATS, APPS, mono, rgba = D.art, D.icon, D.MOVIES, D.CHANNELS, D.CATS, D.APPS, D.mono, D.rgba
safe, ann, ring, g_tabbar = D.safe, D.ann, D.ring, D.g_tabbar

D.ICONS.update({
    "home": '<path d="M4 11l8-6.5 8 6.5V19a1.5 1.5 0 0 1-1.5 1.5H15v-5h-6v5H5.5A1.5 1.5 0 0 1 4 19z"/>',
    "tv": '<rect x="3" y="6" width="18" height="12" rx="2.5"/><path d="M9 21h6M8 2.5l4 3.5 4-3.5"/>',
    "film": '<rect x="3.5" y="4" width="17" height="16" rx="2.5"/><path d="M7.5 4v16M16.5 4v16M3.5 9h4M3.5 15h4M16.5 9h4M16.5 15h4"/>',
    "stack": '<rect x="4" y="8" width="16" height="12" rx="2.5"/><path d="M6.5 5h11M9 2.5h6"/>',
    "up": '<path d="M6 15l6-6 6 6"/>',
    "down": '<path d="M6 9l6 6 6-6"/>',
})

L_CSS = """
.step{position:absolute;z-index:62;width:52px;height:52px;margin:-26px 0 0 -26px;border-radius:26px;background:#FFD60A;color:#141414;font:800 24px/52px Inter,sans-serif;text-align:center;box-shadow:0 4px 16px rgba(0,0,0,.55)}
.paths{position:absolute;left:0;top:0;z-index:61;pointer-events:none}
.legend{position:absolute;z-index:63;background:rgba(14,15,20,.93);border:1px solid rgba(255,255,255,.18);border-radius:28px;padding:26px 30px;box-sizing:border-box;box-shadow:0 30px 60px rgba(0,0,0,.5)}
.legend h4{margin:0 0 6px;font-size:30px;font-weight:700}
.legend .r{display:flex;align-items:center;gap:16px;font-size:24px;padding:11px 0;border-top:1px solid rgba(255,255,255,.12)}
.legend .r span:first-child{flex:1;color:#D9DBE0}
.legend .k{font-weight:700;color:#FFD60A;white-space:nowrap}
.legend .n{min-width:44px;padding:0 10px;box-sizing:border-box;height:36px;border-radius:10px;background:#FFFFFF;color:#0A0B0E;font-weight:800;display:flex;align-items:center;justify-content:center;flex:none}
.hideNotes .step,.hideNotes .paths,.hideNotes .legend{display:none}
.rail{position:absolute;z-index:20;border-radius:44px;display:flex;flex-direction:column;box-sizing:border-box}
"""
CSS = D.G_CSS + L_CSS

# ---------------------------------------------------------------- shared bits
CW = [(MOVIES[1], 62, "48 min left"), (MOVIES[2], 25, "1 h 12 min left"), (MOVIES[5], 84, "22 min left"),
      (MOVIES[3], 40, "1 h 10 min left"), (MOVIES[6], 15, "1 h 24 min left"), (MOVIES[7], 55, "40 min left")]
FAV = [CHANNELS[2], CHANNELS[0], CHANNELS[3], CHANNELS[6], CHANNELS[1], CHANNELS[4]]
CH_ART = {101: 7, 102: 1, 103: 8, 104: 4, 105: 9, 106: 2, 107: 6, 108: 5}

def sheen(f):
    return '<div class="sheen"></div>' if f else ""

def cw_row(w, h, n, focus=None, gap=32, title_on_card=True):
    out = ""
    for i, (mv, p, _) in enumerate(CW[:n]):
        f = i == focus
        out += (f'<div class="card{" f" if f else ""}" style="width:{w}px;height:{h}px"><div class="fill" style="{art(mv["a"])}"></div>'
                f'{"<div class=\"ptitle\" style=\"font-size:22px\">" + mv["t"] + "</div>" if title_on_card else ""}'
                f'<div class="prog"><i style="width:{p}%"></i></div>{sheen(f)}</div>')
    return f'<div style="display:flex;gap:{gap}px">{out}</div>'

def fav_row(w, h, n, focus=None, gap=32):
    out = ""
    for i, ch in enumerate(FAV[:n]):
        f = i == focus
        out += (f'<div class="card{" f" if f else ""}" style="width:{w}px;height:{h}px"><div class="fill" style="{art(CH_ART[ch[0]])}"></div>'
                f'<div class="fill" style="background:linear-gradient(0deg,rgba(0,0,0,.65),transparent 60%)"></div>'
                f'<div class="logo" style="position:absolute;left:16px;top:16px;width:64px;height:42px;background:{ch[2]};font-size:20px">{mono(ch[1])}</div>'
                f'<div style="position:absolute;right:16px;top:18px" class="live">LIVE</div>'
                f'<div style="position:absolute;left:18px;right:18px;bottom:26px;font-size:24px;font-weight:700">{ch[1]}</div>'
                f'<div class="prog" style="bottom:12px"><i style="width:{ch[5]}%"></i></div>{sheen(f)}</div>')
    return f'<div style="display:flex;gap:{gap}px">{out}</div>'

def app_row(w, h, n, focus=None, gap=24, horizontal=False):
    out = ""
    for i, (name, ic, col) in enumerate(APPS[:n]):
        f = i == focus
        lay = "flex-direction:row;gap:14px" if horizontal else "flex-direction:column;gap:6px"
        out += (f'<div class="card glass{" f" if f else ""}" style="width:{w}px;height:{h}px;display:flex;{lay};justify-content:center;align-items:center;'
                f'background:linear-gradient(160deg,{rgba(col,.6)},{rgba(col,.25)})">{icon(ic, 34, 2)}<div style="font-size:24px;font-weight:600">{name}</div>{sheen(f)}</div>')
    return f'<div style="display:flex;gap:{gap}px">{out}</div>'

def paths(lines):
    """lines: list of point lists [(x,y),...]; drawn as arrows."""
    pl = "".join(f'<polyline points="{" ".join(f"{x},{y}" for x, y in pts)}" fill="none" stroke="#FFD60A" stroke-width="5" stroke-linejoin="round" stroke-linecap="round" marker-end="url(#ah)"/>' for pts in lines)
    return ('<svg class="paths" aria-hidden="true" width="1920" height="1080" viewBox="0 0 1920 1080">'
            '<defs><marker id="ah" viewBox="0 0 10 10" refX="7" refY="5" markerWidth="5" markerHeight="5" orient="auto-start-reverse">'
            '<path d="M0 0L10 5L0 10z" fill="#FFD60A"/></marker></defs>' + pl + '</svg>')

def step(x, y, t):
    return f'<div class="step" style="left:{x}px;top:{y}px">{t}</div>'

def legend(x, y, w, title, start, rows):
    r = "".join(f'<div class="r"><span>{a}</span><span class="k">{k}</span><span class="n">{n}</span></div>' for a, k, n in rows)
    return (f'<div class="legend" style="left:{x}px;top:{y}px;width:{w}px"><h4>{title}</h4>'
            f'<div style="font-size:22px;color:#C4C7CE;margin-bottom:10px">Start: {start} · number = presses</div>{r}</div>')

def scrim(css):
    return f'<div class="fill" style="background:{css}"></div>'

# ================================================================ A · TABS + ROWS
def a_home():
    m = MOVIES[0]
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
{scrim("linear-gradient(90deg,rgba(10,11,14,.82) 0%,rgba(10,11,14,.25) 50%,transparent 70%),linear-gradient(180deg,rgba(10,11,14,.35) 0%,transparent 16%,transparent 26%,rgba(10,11,14,.8) 42%,#0A0B0E 62%)")}
{g_tabbar("Home")}
<div style="position:absolute;left:96px;top:160px;width:1000px;display:flex;flex-direction:column;gap:14px">
  <div class="meta" style="color:#E4E6EA">Featured movie</div>
  <h1 style="margin:0;font-size:88px;line-height:1;font-weight:700;letter-spacing:-.02em">{m['t']}</h1>
  <div class="meta">{m['y']} · {m['g']} · {m['r']}</div>
  <div style="display:flex;gap:24px;margin-top:10px"><div class="btn g">{icon('play',26)}Play</div><div class="btn g">{icon('info',28)}More info</div></div>
</div>
<h2 class="rowh" style="position:absolute;left:96px;top:432px">Continue watching</h2>
<div style="position:absolute;left:96px;top:500px">{cw_row(320, 180, 6, focus=0)}</div>
<div style="position:absolute;left:96px;top:694px;display:flex;gap:14px;align-items:baseline"><span style="font-size:26px;font-weight:600">Saltwater Kings</span><span class="meta">48 min left</span></div>
<h2 class="rowh" style="position:absolute;left:96px;top:748px">Favourite channels</h2>
<div style="position:absolute;left:96px;top:804px">{fav_row(320, 180, 6)}</div>
<div style="position:absolute;left:96px;top:1018px;opacity:.7">{app_row(200, 108, 7)}</div>
{safe()}
{ann(500,436,"● Shown focused · ← → in row · ↑ hero · ↓ favourites, then apps (scrolls)")}
"""

def a_path():
    rows = [("Continue a film", "↓ ↓ OK", 3), ("Favourite channel", "↓ ↓ ↓ OK", 4), ("Launch an app", "↓ ×4 OK", 5),
            ("Live · Movies · Settings", "→ · →→ · →×5", "1·2·5")]
    return a_home() + paths([
        [(676, 128), (676, 150), (300, 330)],          # tab -> hero Play
        [(180, 412), (180, 486)],                       # hero -> CW
        [(256, 680), (256, 792)],                       # CW -> fav
        [(330, 986), (330, 1036)],                      # fav -> apps
        [(700, 134), (1270, 134)],                      # along tabs
    ]) + step(588, 90, "S") + step(320, 372, "1") + step(256, 586, "2") + step(256, 894, "3") + step(380, 1040, "4") \
        + step(808, 160, "1") + step(948, 160, "2") + step(1290, 160, "5") \
        + legend(1220, 210, 604, "A · Tabs + rows", "Home tab", rows)

def a_live():
    return D.g_live()

def a_detail():
    return D.g_detail()

def a_player():
    return D.g_player()

# ================================================================ B · SIDE RAIL
RAIL = [("home", "Home"), ("tv", "Live"), ("film", "Movies"), ("stack", "Series"), ("search", "Search")]

def b_rail(expanded=False, sel="Home", foc=None):
    w = 360 if expanded else 104
    def item(ic, label):
        f, s = label == foc, label == sel
        st = ("background:#FFFFFF;color:#0A0B0E;box-shadow:0 12px 30px rgba(0,0,0,.45);transform:scale(1.06)" if f
              else "background:rgba(255,255,255,.22);color:#fff" if s else "color:#D3D5DA")
        if expanded:
            return f'<div style="height:72px;border-radius:36px;display:flex;align-items:center;gap:20px;padding:0 24px;font-size:28px;font-weight:600;{st}">{icon(ic,32,2.2)}{label}</div>'
        return f'<div aria-label="{label}" style="width:72px;height:72px;border-radius:36px;display:flex;align-items:center;justify-content:center;align-self:center;{st}">{icon(ic,32,2.2)}</div>'
    top = "".join(item(i, l) for i, l in RAIL)
    logo = ('<div style="height:72px;display:flex;align-items:center;justify-content:center;font-size:' + ("30px;justify-content:flex-start;padding-left:24px" if expanded else "22px") +
            ';font-weight:800;letter-spacing:.12em">' + ("JBOS" if expanded else "JB") + '</div>')
    bg = "background:rgba(22,24,30,.82)" if expanded else ""
    return (f'<div class="rail glassd" style="left:96px;top:54px;width:{w}px;height:972px;padding:16px;gap:10px;{bg}">{logo}'
            f'<div style="height:16px"></div>{top}<div style="flex:1"></div>{item("settings", "Settings")}</div>')

def b_home(x=232, rail_expanded=False):
    m = MOVIES[0]
    W = 1824 - x
    return f"""
<div class="blur" style="{art(m['a'])}"></div>
{scrim("rgba(10,11,14,.6)")}
{b_rail(rail_expanded, "Home", "Home" if rail_expanded else None)}
<div style="position:absolute;right:96px;top:54px;font-size:30px;font-weight:600;font-variant-numeric:tabular-nums;z-index:5">20:41</div>
<div class="card" style="position:absolute;left:{x}px;top:54px;width:{W-170}px;height:340px;border-radius:32px">
  <div class="fill" style="{art(m['a'])}"></div>{"" }
  <div class="fill" style="background:linear-gradient(90deg,rgba(10,11,14,.85) 0%,rgba(10,11,14,.3) 55%,transparent 80%)"></div>
  <div style="position:absolute;left:48px;top:50px;display:flex;flex-direction:column;gap:12px;width:760px">
    <div class="meta" style="color:#E4E6EA">Featured movie</div>
    <div style="font-size:76px;font-weight:700;line-height:1;letter-spacing:-.02em">{m['t']}</div>
    <div class="meta">{m['y']} · {m['g']} · {m['r']}</div>
    <div style="display:flex;gap:20px;margin-top:8px"><div class="btn g" style="height:64px">{icon('play',24)}Play</div><div class="btn g" style="height:64px">More info</div></div>
  </div>
</div>
<h2 class="rowh" style="position:absolute;left:{x}px;top:424px">Continue watching</h2>
<div style="position:absolute;left:{x}px;top:476px">{cw_row(300, 169, 6, focus=None if rail_expanded else 0)}</div>
<div style="position:absolute;left:{x}px;top:664px;display:flex;gap:14px;align-items:baseline;{"opacity:0" if rail_expanded else ""}"><span style="font-size:26px;font-weight:600">Saltwater Kings</span><span class="meta">48 min left</span></div>
<h2 class="rowh" style="position:absolute;left:{x}px;top:706px">Favourite channels</h2>
<div style="position:absolute;left:{x}px;top:756px">{fav_row(300, 169, 6)}</div>
<div style="position:absolute;left:{x}px;top:952px">{app_row(212, 72, 7, horizontal=True)}</div>
{safe()}
"""

def b_home_main():
    return b_home() + ann(1000, 340, "◆ Initial focus: first Continue watching card · ← opens the rail")

def b_path():
    rows = [("Continue a film", "OK", 1), ("Favourite channel", "↓ OK", 2), ("Launch an app", "↓ ↓ OK", 3),
            ("Live · Movies · Settings", "← then ↓ · ↓↓ · ↓×5", "2·3·6")]
    # rail expanded, content pushed right
    return b_home(x=500, rail_expanded=True) + paths([
        [(650, 560), (470, 560), (470, 215), (430, 215)],   # CW1 -> rail Home (←)
        [(150, 250), (150, 300)], [(150, 330), (150, 380)],   # Home -> Live -> Movies
        [(240, 420), (240, 960)],                             # -> Settings
        [(780, 660), (780, 744)],                             # CW -> fav
        [(880, 940), (880, 966)],                             # fav -> apps
    ]) + step(650, 560, "S") + step(380, 214, "1") + step(380, 300, "2") + step(380, 386, "3") + step(380, 990, "6") \
        + step(780, 840, "1") + step(950, 990, "2") \
        + legend(1180, 470, 644, "B · Side rail", "first Continue watching card", rows) \
        + ann(500, 1036, "Rail open: content slides right, focus lands on the current section")

def b_live():
    pills = "".join(f'<div class="tab{" sel" if c == "News" else ""}" style="height:52px;font-size:26px;padding:0 24px">{c}</div>' for c, _ in CATS[:7])
    rows = ""
    for i, ch in enumerate(CHANNELS[:7]):
        f = i == 2
        st = "background:#FFFFFF;color:#0A0B0E;transform:scale(1.03);box-shadow:0 22px 44px rgba(0,0,0,.5);position:relative;z-index:3" if f else ""
        sub = "#3B3F47" if f else "#C4C7CE"
        rows += (f'<div style="height:96px;border-radius:18px;display:flex;align-items:center;gap:20px;padding:0 22px;{st}">'
                 f'<span style="width:52px;font-size:24px;font-weight:600;color:{sub}">{ch[0]}</span>'
                 f'<div class="logo" style="width:88px;height:58px;background:{ch[2]};font-size:24px">{mono(ch[1])}</div>'
                 f'<div style="flex:1;display:flex;flex-direction:column;gap:4px"><span style="font-size:28px;font-weight:600">{ch[1]}</span><span style="font-size:24px;color:{sub}">{ch[3]} · {ch[4]}</span></div></div>')
    ch = CHANNELS[2]
    return f"""
<div class="blur" style="{art(8)}"></div>{scrim("rgba(10,11,14,.6)")}
{b_rail(False, "Live")}
<div class="tabs glass" style="position:absolute;left:232px;top:54px">{pills}</div>
<div style="position:absolute;right:96px;top:66px;font-size:30px;font-weight:600">20:41</div>
<div style="position:absolute;left:232px;top:156px;width:860px;display:flex;flex-direction:column;gap:10px">{rows}</div>
<div class="glassd" style="position:absolute;left:1124px;top:156px;width:700px;height:870px;border-radius:32px;overflow:hidden">
  <div style="position:relative;height:394px;{art(8)}"><div class="live" style="position:absolute;left:22px;top:22px">LIVE</div></div>
  <div style="padding:30px 36px;display:flex;flex-direction:column;gap:14px">
    <div class="meta" style="text-transform:uppercase;letter-spacing:.08em;font-size:22px">Now · {ch[4]}</div>
    <div style="font-size:44px;font-weight:700">{ch[3]}</div>
    <div style="height:6px;border-radius:3px;background:rgba(255,255,255,.22)"><div style="width:58%;height:100%;border-radius:3px;background:#fff"></div></div>
    <p style="margin:0;font-size:26px;line-height:1.4;color:#D9DBE0">Highland Rovers host Port Ellis in the league decider.</p>
    <div class="meta" style="text-transform:uppercase;letter-spacing:.08em;font-size:22px;margin-top:10px">Next · {ch[7]}</div>
    <div style="font-size:30px;font-weight:600">{ch[6]}</div>
  </div>
</div>
{safe()}
{ann(232,126,"◆ Initial focus: selected category pill (News) · ↓ channels · ← rail")}
{ann(560,990,"● ↑↓ channels · OK plays · ↑ from first row = pills")}
"""

def b_detail():
    m = MOVIES[1]
    return f"""
<div class="fill" style="{art(m['a'])};left:760px"></div>
<div class="glassd" style="position:absolute;left:0;top:0;width:860px;height:1080px;border-radius:0 40px 40px 0;background:rgba(18,20,26,.82)"></div>
<div style="position:absolute;left:96px;top:54px;width:700px;height:972px;display:flex;flex-direction:column;gap:22px">
  <div class="meta">Movies / Adventure</div>
  <div style="flex:1"></div>
  <h1 style="margin:0;font-size:92px;line-height:1;font-weight:700;letter-spacing:-.02em">Saltwater<br>Kings</h1>
  <div style="display:flex;gap:12px;align-items:center" class="meta">{m['y']} · {m['r']} <span class="chip">{m['c']}</span><span class="chip">HD</span><span class="chip">5.1</span></div>
  <p style="margin:0;font-size:28px;line-height:1.4;color:#E4E6EA">{m['s']}</p>
  <div style="display:flex;flex-direction:column;gap:16px;margin-top:12px">
    <div class="btn f" style="align-self:flex-start">{icon('play',26)}Resume · 1:12:40</div>
    <div class="btn g" style="align-self:flex-start">Play from beginning</div>
  </div>
  <div style="flex:1"></div>
  <div style="display:flex;flex-direction:column;gap:10px;font-size:26px"><div><span class="meta">Director </span>Mara Ellison</div><div><span class="meta">Cast </span>Theo Hart, June Okafor, Ravi Lund</div></div>
</div>
{safe()}
{ann(560,596,"◆ Initial focus: Resume · ↓ Play from beginning · Back returns")}
"""

def b_player():
    m = MOVIES[1]
    def item(ic, t, f=False):
        st = "background:#FFFFFF;color:#0A0B0E;transform:scale(1.04);box-shadow:0 14px 30px rgba(0,0,0,.45)" if f else "background:rgba(255,255,255,.1);color:#fff"
        return f'<div style="height:76px;border-radius:38px;display:flex;align-items:center;gap:18px;padding:0 28px;font-size:28px;font-weight:600;{st}">{icon(ic,30,2.2)}{t}</div>'
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
{scrim("linear-gradient(90deg,transparent 50%,rgba(0,0,0,.5) 80%),linear-gradient(0deg,rgba(0,0,0,.6) 0%,transparent 22%)")}
<div class="glassd" style="position:absolute;left:1264px;top:54px;width:560px;height:840px;border-radius:32px;background:rgba(22,24,30,.78);padding:36px;box-sizing:border-box;display:flex;flex-direction:column;gap:16px">
  <div style="font-size:40px;font-weight:700">{m['t']}</div>
  <div class="meta">{m['y']} · {m['r']} · ends at 21:22</div>
  <div style="height:20px"></div>
  {item('pause','Pause',True)}{item('back','Back 10 s')}{item('fwd','Forward 10 s')}{item('audio','Audio · English 5.1')}{item('info','Details')}
</div>
<div style="position:absolute;left:96px;right:96px;bottom:54px;display:flex;align-items:center;gap:24px;font-size:26px;font-weight:600;font-variant-numeric:tabular-nums">
  <span>1:12:40</span><div style="flex:1;height:10px;border-radius:5px;background:rgba(255,255,255,.25);position:relative"><div style="width:62%;height:100%;border-radius:5px;background:#fff"></div><div style="position:absolute;left:62%;top:50%;width:26px;height:26px;margin:-13px 0 0 -13px;border-radius:13px;background:#fff"></div></div><span style="color:#C4C7CE">−41:20</span>
</div>
{ann(820,300,"◆ Initial focus: Pause · ↑↓ actions · ← → seek 10 s from anywhere")}
{safe()}
"""

# ================================================================ C · TOP SHELF
SHELVES = ["Continue watching", "Favourite channels", "Apps", "Recently added"]

def c_home():
    m = MOVIES[1]
    labels = "".join(
        f'<span style="font-size:{32 if i == 0 else 26}px;font-weight:{700 if i == 0 else 600};color:{"#FFFFFF" if i == 0 else "rgba(255,255,255,.55)"}">{s}</span>'
        for i, s in enumerate(SHELVES))
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
{scrim("linear-gradient(90deg,rgba(10,11,14,.8) 0%,rgba(10,11,14,.2) 55%,transparent 75%),linear-gradient(180deg,rgba(10,11,14,.4) 0%,transparent 14%,transparent 45%,rgba(10,11,14,.85) 66%,#0A0B0E 85%)")}
<div style="position:absolute;left:96px;top:54px;font-size:26px;font-weight:800;letter-spacing:.14em;opacity:.85">JBOS</div>
<div class="glass" style="position:absolute;left:50%;top:54px;transform:translateX(-50%);height:52px;border-radius:26px;padding:0 24px;display:flex;align-items:center;gap:10px;font-size:24px;font-weight:600;color:#E4E6EA">{icon('up',26,2.4)}Home · Live · Movies · Series · Search · Settings</div>
<div style="position:absolute;right:96px;top:54px;font-size:30px;font-weight:600">20:41</div>
<div style="position:absolute;left:96px;top:220px;width:1000px;display:flex;flex-direction:column;gap:16px">
  <div class="meta" style="color:#E4E6EA">Continue watching · Movie</div>
  <h1 style="margin:0;font-size:108px;line-height:1;font-weight:700;letter-spacing:-.025em">{m['t']}</h1>
  <div class="meta">{m['y']} · {m['g']} · {m['r']} · 12</div>
  <p style="margin:0;font-size:30px;line-height:1.4;color:#E8E9EC;width:900px">{m['s']}</p>
  <div style="display:flex;align-items:center;gap:20px;margin-top:6px"><div style="width:420px;height:8px;border-radius:4px;background:rgba(255,255,255,.25)"><div style="width:62%;height:100%;border-radius:4px;background:#fff"></div></div><span class="meta" style="color:#E4E6EA">48 min left · OK resumes</span></div>
</div>
<div style="position:absolute;left:96px;top:700px;display:flex;gap:44px;align-items:baseline">{labels}</div>
<div style="position:absolute;left:96px;top:772px">{cw_row(288, 162, 6, focus=0, gap=36)}</div>
<div style="position:absolute;left:96px;top:978px;display:flex;align-items:center;gap:10px;font-size:24px;color:#C4C7CE">{icon('down',24,2.4)}Favourite channels</div>
{safe()}
"""

def c_home_main():
    return c_home() + ann(560, 642, "◆ Initial focus: first shelf item · the big area always shows the focused item")

def c_path():
    rows = [("Continue a film", "OK", 1), ("Favourite channel", "↓ OK", 2), ("Launch an app", "↓ ↓ OK", 3),
            ("Live · Movies · Settings", "↑ then → · →→ · →×5", "2·3·6")]
    return c_home() + paths([
        [(240, 760), (240, 740), (560, 740), (580, 728)],     # shelf 1 -> favourites label (↓ swaps)
        [(860, 740), (1010, 740), (1030, 728)],               # -> apps
        [(160, 770), (160, 120), (700, 120), (720, 96)],      # ↑ reveals the menu
    ]) + step(240, 852, "S") + step(700, 690, "1") + step(1080, 690, "2") + step(780, 150, "1") \
        + ann(830, 128, "↑ shows the tab bar → Live 2 · Movies 3 · Settings 6") \
        + ann(1160, 760, "↓ swaps the shelf in place; one row on screen at a time") \
        + legend(1220, 250, 604, "C · Top Shelf", "first shelf item", rows)

def c_live():
    ch = CHANNELS[2]
    pills = "".join(f'<div class="tab{" sel" if c == "Sports" else ""}" style="height:52px;font-size:26px;padding:0 24px">{c}</div>' for c, _ in CATS[:7])
    cards = ""
    for i, c in enumerate(CHANNELS[:6]):
        f = i == 2
        cards += (f'<div style="display:flex;flex-direction:column;gap:14px;width:272px;flex:none">'
                  f'<div class="card{" f" if f else ""}" style="width:272px;height:153px"><div class="fill" style="{art(CH_ART[c[0]])}"></div>'
                  f'<div class="logo" style="position:absolute;left:14px;top:14px;width:60px;height:40px;background:{c[2]};font-size:20px">{mono(c[1])}</div>{sheen(f)}</div>'
                  f'<div style="font-size:26px;font-weight:600;{"margin-top:12px" if f else ""}">{c[0]} {c[1]}</div><div class="meta" style="margin-top:-8px">{c[3]}</div></div>')
    return f"""
<div class="fill" style="{art(8)}"></div>
{scrim("linear-gradient(90deg,rgba(10,11,14,.75) 0%,transparent 55%),linear-gradient(180deg,rgba(10,11,14,.45) 0%,transparent 18%,transparent 40%,rgba(10,11,14,.88) 66%,#0A0B0E 88%)")}
<div style="position:absolute;right:96px;top:54px;font-size:30px;font-weight:600">20:41</div>
<div style="position:absolute;left:96px;top:120px;display:flex;flex-direction:column;gap:12px;width:900px">
  <div style="display:flex;gap:14px;align-items:center"><div class="logo" style="width:84px;height:56px;background:{ch[2]};font-size:24px">{mono(ch[1])}</div><span style="font-size:30px;font-weight:600">{ch[0]} · {ch[1]}</span><span class="live">LIVE</span></div>
  <h1 style="margin:0;font-size:84px;font-weight:700;letter-spacing:-.02em">{ch[3]}</h1>
  <div class="meta">{ch[4]} · 50 min left · Next {ch[7]} {ch[6]}</div>
</div>
<div class="tabs glass" style="position:absolute;left:96px;top:640px">{pills}</div>
<div style="position:absolute;left:96px;top:740px;display:flex;gap:36px">{cards}</div>
{safe()}
{ann(1100,300,"◆ Initial focus: last channel watched · ← → zap · preview follows after 600 ms")}
{ann(1100,350,"↑ category pills · OK full screen")}
"""

def c_detail():
    m = MOVIES[1]
    tabs = '<div class="tabs glass"><div class="tab sel">Overview</div><div class="tab">Cast &amp; crew</div><div class="tab">Audio</div></div>'
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
{scrim("radial-gradient(ellipse at 50% 45%,rgba(10,11,14,.35) 0%,rgba(10,11,14,.75) 70%),linear-gradient(0deg,#0A0B0E 0%,transparent 35%)")}
<div style="position:absolute;left:0;right:0;top:170px;display:flex;flex-direction:column;align-items:center;gap:20px;text-align:center">
  <div class="meta" style="color:#E4E6EA">Movie · Adventure</div>
  <h1 style="margin:0;font-size:120px;line-height:1;font-weight:700;letter-spacing:-.025em">{m['t']}</h1>
  <div style="display:flex;gap:12px;align-items:center" class="meta">{m['y']} · {m['r']} <span class="chip">{m['c']}</span><span class="chip">HD</span><span class="chip">5.1</span></div>
  <p style="margin:0;font-size:30px;line-height:1.4;color:#E8E9EC;width:1240px">{m['s']}</p>
  <div style="display:flex;gap:28px;margin-top:18px"><div class="btn f">{icon('play',26)}Resume · 1:12:40</div><div class="btn g">Play from beginning</div></div>
</div>
<div style="position:absolute;left:0;right:0;top:800px;display:flex;flex-direction:column;align-items:center;gap:26px">{tabs}
  <div style="font-size:28px;color:#E4E6EA"><span class="meta">Director </span>Mara Ellison   ·   <span class="meta">Cast </span>Theo Hart, June Okafor, Ravi Lund</div></div>
{safe()}
{ann(1200,672,"◆ Initial focus: Resume · ↓ info tabs")}
"""

def c_player():
    m = MOVIES[1]
    opts = ""
    for t, s in [("English 5.1", True), ("English stereo", False), ("Français stereo", False)]:
        st = "background:#FFFFFF;color:#0A0B0E;transform:scale(1.06);box-shadow:0 14px 30px rgba(0,0,0,.45)" if s else "background:rgba(255,255,255,.12)"
        opts += f'<div style="height:72px;border-radius:36px;padding:0 32px;display:flex;align-items:center;gap:12px;font-size:28px;font-weight:600;{st}">{icon("check",26,2.6) if s else ""}{t}</div>'
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
{scrim("linear-gradient(0deg,rgba(0,0,0,.75) 0%,transparent 45%)")}
<div style="position:absolute;left:96px;top:520px;display:flex;flex-direction:column;gap:8px"><div style="font-size:44px;font-weight:700">{m['t']}</div><div class="meta">1:12:40 of 2:08:00 · ends at 21:22</div></div>
<div style="position:absolute;left:96px;right:96px;top:650px;height:6px;border-radius:3px;background:rgba(255,255,255,.3)"><div style="width:62%;height:100%;border-radius:3px;background:#fff"></div></div>
<div class="glassd" style="position:absolute;left:96px;right:96px;top:704px;height:322px;border-radius:32px;background:rgba(22,24,30,.8);padding:30px 40px;box-sizing:border-box;display:flex;flex-direction:column;gap:26px">
  <div class="tabs" style="padding:0;gap:8px"><div class="tab">Info</div><div class="tab sel">Audio</div></div>
  <div style="display:flex;gap:20px">{opts}</div>
  <div class="meta">The drawer slides up from the bottom; the film keeps playing above it.</div>
</div>
{ann(96,460,"Overlay: just title + thin progress · OK play/pause · ← → seek · ↓ opens the drawer")}
{ann(1150,720,"◆ Drawer focus: current audio track")}
{safe()}
"""

# ================================================================ D · LIVE-FIRST
def d_top(sel="Home"):
    items = ""
    for t in ["Guide", "Movies", "Series"]:
        items += f'<div class="tab{" sel" if t == sel else ""}" style="height:52px;font-size:26px;padding:0 22px">{t}</div>'
    items += f'<div class="tab" style="height:52px;padding:0 16px">{icon("search",28,2.2)}</div><div class="tab" style="height:52px;padding:0 16px">{icon("settings",28,2.2)}</div>'
    return (f'<div style="position:absolute;left:96px;right:96px;top:54px;height:60px;display:flex;align-items:center;gap:24px;z-index:10">'
            f'<div style="font-size:28px;font-weight:800;letter-spacing:.14em">JBOS</div><div style="flex:1"></div>'
            f'<div class="tabs glass" style="padding:4px">{items}</div><div style="font-size:30px;font-weight:600;margin-left:12px">20:41</div></div>')

def d_home(focus_preview=True):
    ch = CHANNELS[2]
    favs = ""
    for i, c in enumerate(FAV[:6]):
        cur = i == 0
        favs += (f'<div style="height:94px;border-radius:18px;display:flex;align-items:center;gap:16px;padding:0 18px;{"background:rgba(255,255,255,.16)" if cur else ""}">'
                 f'<div class="logo" style="width:72px;height:48px;background:{c[2]};font-size:20px">{mono(c[1])}</div>'
                 f'<div style="flex:1;min-width:0;display:flex;flex-direction:column;gap:4px"><span style="font-size:26px;font-weight:600">{c[1]}</span>'
                 f'<span style="font-size:24px;color:#C4C7CE;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">{c[3]}</span></div>'
                 f'<span style="font-size:24px;color:#C4C7CE">{c[0]}</span></div>')
    pf = "transform:scale(1.02);box-shadow:0 0 0 4px #FFFFFF,0 40px 80px rgba(0,0,0,.6);z-index:3" if focus_preview else ""
    return f"""
<div class="blur" style="{art(8)}"></div>{scrim("rgba(10,11,14,.62)")}
{d_top("Home")}
<div class="card" style="position:absolute;left:96px;top:144px;width:1200px;height:675px;border-radius:28px;{pf}">
  <div class="fill" style="{art(8)}"></div>
  <div class="fill" style="background:linear-gradient(0deg,rgba(0,0,0,.8) 0%,transparent 40%)"></div>
  <div class="live" style="position:absolute;left:28px;top:26px">LIVE</div>
  <div style="position:absolute;left:32px;right:32px;bottom:28px;display:flex;align-items:flex-end;gap:22px">
    <div class="logo" style="width:96px;height:64px;background:{ch[2]};font-size:26px">{mono(ch[1])}</div>
    <div style="flex:1;display:flex;flex-direction:column;gap:6px"><div class="meta" style="color:#E4E6EA">{ch[0]} · {ch[1]} · last watched</div><div style="font-size:44px;font-weight:700">{ch[3]}</div>
    <div style="height:6px;border-radius:3px;background:rgba(255,255,255,.25)"><div style="width:58%;height:100%;border-radius:3px;background:#fff"></div></div></div>
    <div class="meta" style="color:#E4E6EA">OK full screen</div>
  </div>
</div>
<div class="glassd" style="position:absolute;left:1328px;top:144px;width:496px;height:675px;border-radius:28px;padding:16px;box-sizing:border-box;display:flex;flex-direction:column;gap:8px">
  <div style="display:flex;justify-content:space-between;padding:6px 10px 4px"><span style="font-size:28px;font-weight:700">Favourites</span><span class="meta">now</span></div>{favs}
</div>
<div class="meta" style="position:absolute;left:96px;top:852px;color:#E4E6EA;font-size:26px;font-weight:600">Continue watching</div>
<div style="position:absolute;left:96px;top:894px">{cw_row(240, 135, 3, gap=28)}</div>
<div class="meta" style="position:absolute;left:928px;top:852px;color:#E4E6EA;font-size:26px;font-weight:600">Apps</div>
<div style="position:absolute;left:928px;top:894px">{app_row(132, 120, 6, gap=16)}</div>
{safe()}
"""

def d_home_main():
    return d_home() + ann(210, 170, "◆ Initial focus: the live preview (last channel, muted) · → favourites · ↓ continue · ↑ menu")

def d_path():
    rows = [("Continue a film", "↓ OK", 2), ("Favourite channel", "OK (last) · → ↓… OK", "1–3"), ("Launch an app", "↓ →→→ OK", 5),
            ("Guide · Movies · Settings", "↑ · ↑→ · ↑→×4", "1·2·5")]
    return d_home() + paths([
        [(1200, 300), (1380, 300)],                          # preview -> favourites
        [(220, 820), (220, 884)],                            # preview -> CW
        [(340, 1040), (930, 1040)],                          # CW -> apps (→→→)
        [(1100, 150), (1160, 100)],                          # ↑ menu
    ]) + step(250, 640, "S") + step(1420, 340, "1") + step(220, 960, "1") + step(1060, 1040, "4") + step(1210, 84, "1") \
        + legend(380, 170, 700, "D · Live-first", "the live preview", rows)

def d_live():
    times = ["08:30", "09:00", "09:30", "10:00"]
    x0, ppm = 480, 1312 / 120
    sched = {101: [("08:00", "09:00", "Morning Briefing"), ("09:00", "09:30", "World Desk"), ("09:30", "10:30", "Markets Today")],
             102: [("08:30", "09:15", "Coastal Kitchens"), ("09:15", "10:00", "Tide Tables"), ("10:00", "10:30", "Harbour Lights")],
             103: [("07:45", "09:45", "Match Day Live"), ("09:45", "10:30", "Post-match")],
             104: [("07:20", "09:11", "Glass Orchard"), ("09:11", "10:58", "Paper Lanterns")],
             105: [("08:15", "09:10", "Rivers of Ice"), ("09:10", "10:05", "Night Birds"), ("10:05", "10:30", "Short Films")]}
    def mins(t):
        h, m = t.split(":"); return (int(h) - 8) * 60 + int(m) - 30
    rows = ""
    for c in CHANNELS[:5]:
        bl = ""
        for a, b, t in sched[c[0]]:
            s, e = max(mins(a), 0), min(mins(b), 120)
            f = c[0] == 103 and t == "Match Day Live"
            st = "background:#FFFFFF;color:#0A0B0E;transform:scale(1.03);box-shadow:0 16px 36px rgba(0,0,0,.5);z-index:3" if f else "background:rgba(255,255,255,.1)"
            bl += (f'<div style="position:absolute;left:{s*ppm:.0f}px;top:6px;width:{(e-s)*ppm-8:.0f}px;height:68px;border-radius:14px;padding:0 16px;box-sizing:border-box;display:flex;flex-direction:column;justify-content:center;overflow:hidden;{st}">'
                   f'<div style="font-size:24px;font-weight:600;white-space:nowrap">{t}</div><div style="font-size:20px;opacity:.7">{a} – {b}</div></div>')
        rows += (f'<div style="position:relative;height:80px;display:flex"><div style="width:{x0-128}px;display:flex;align-items:center;gap:14px;flex:none">'
                 f'<div class="logo" style="width:64px;height:42px;background:{c[2]};font-size:18px">{mono(c[1])}</div><span style="font-size:24px;font-weight:600">{c[0]} {c[1]}</span></div>'
                 f'<div style="position:relative;flex:1">{bl}</div></div>')
    th = "".join(f'<div class="meta" style="position:absolute;left:{x0-128+i*30*ppm:.0f}px;top:0">{t}</div>' for i, t in enumerate(times))
    ch = CHANNELS[2]
    return f"""
<div class="blur" style="{art(8)}"></div>{scrim("rgba(10,11,14,.62)")}
{d_top("Guide")}
<div class="card" style="position:absolute;left:96px;top:144px;width:576px;height:324px;border-radius:24px"><div class="fill" style="{art(8)}"></div><div class="live" style="position:absolute;left:18px;top:18px">LIVE</div></div>
<div style="position:absolute;left:712px;top:150px;width:1112px;display:flex;flex-direction:column;gap:12px">
  <div class="meta" style="color:#E4E6EA">{ch[0]} · {ch[1]} · {ch[4]}</div>
  <div style="font-size:60px;font-weight:700;line-height:1.05">{ch[3]}</div>
  <p style="margin:0;font-size:28px;line-height:1.4;color:#D9DBE0">Highland Rovers host Port Ellis in the league decider, with full coverage from the touchline.</p>
  <div class="meta">Next {ch[7]} · {ch[6]}</div>
</div>
<div class="glassd" style="position:absolute;left:96px;top:500px;width:1728px;height:526px;border-radius:28px;padding:20px 32px;box-sizing:border-box">
  <div style="position:relative;height:36px">{th}</div>
  <div style="display:flex;flex-direction:column">{rows}</div>
  <div style="position:absolute;left:{32+x0-128+11*ppm:.0f}px;top:48px;width:2px;height:410px;background:#FFFFFF;opacity:.7"></div>
</div>
{safe()}
{ann(712,436,"◆ Initial focus: now, on the channel you were watching · ↑↓ channel · ← → time · OK plays")}
"""

def d_detail():
    m = MOVIES[1]
    return d_home(focus_preview=False) + f"""
<div class="fill" style="background:rgba(10,11,14,.6);z-index:20"></div>
<div class="glassd" style="position:absolute;left:1060px;top:0;width:860px;height:1080px;border-radius:40px 0 0 40px;background:rgba(20,22,28,.94);z-index:21"></div>
<div style="position:absolute;left:1124px;top:54px;width:700px;height:972px;z-index:22;display:flex;flex-direction:column;gap:22px">
  <div class="card" style="width:700px;height:300px;border-radius:24px"><div class="fill" style="{art(m['a'])}"></div></div>
  <h1 style="margin:0;font-size:68px;font-weight:700;letter-spacing:-.02em">{m['t']}</h1>
  <div style="display:flex;gap:12px;align-items:center" class="meta">{m['y']} · {m['r']} <span class="chip">{m['c']}</span><span class="chip">HD</span></div>
  <p style="margin:0;font-size:28px;line-height:1.4;color:#E4E6EA">{m['s']}</p>
  <div class="btn f" style="justify-content:center">{icon('play',26)}Resume · 1:12:40</div>
  <div class="btn g" style="justify-content:center">Play from beginning</div>
  <div class="meta" style="font-size:24px">Mara Ellison · Theo Hart, June Okafor</div>
</div>
{ann(120,900,"Detail opens as a side sheet; the live preview keeps playing behind it. Back closes it.")}
{ann(130,640,"◆ Sheet focus: Resume · ↓ Play from beginning")}
"""

def d_player():
    rows = ""
    for i, c in enumerate(CHANNELS[:8]):
        cur = c[0] == 103
        f = c[0] == 104
        st = ("background:#FFFFFF;color:#0A0B0E;transform:scale(1.04);box-shadow:0 16px 36px rgba(0,0,0,.5);position:relative;z-index:3" if f
              else "background:rgba(255,255,255,.18)" if cur else "")
        sub = "#3B3F47" if f else "#C4C7CE"
        rows += (f'<div style="height:94px;border-radius:18px;display:flex;align-items:center;gap:16px;padding:0 18px;{st}">'
                 f'<span style="width:48px;font-size:24px;font-weight:600;color:{sub}">{c[0]}</span>'
                 f'<div class="logo" style="width:66px;height:44px;background:{c[2]};font-size:18px">{mono(c[1])}</div>'
                 f'<div style="display:flex;flex-direction:column;gap:2px;min-width:0"><span style="font-size:26px;font-weight:600">{c[1]}</span><span style="font-size:24px;color:{sub};white-space:nowrap">{c[3]}</span></div></div>')
    ch = CHANNELS[2]
    return f"""
<div class="fill" style="{art(8)}"></div>
{scrim("linear-gradient(90deg,rgba(0,0,0,.55) 0%,transparent 40%),linear-gradient(0deg,rgba(0,0,0,.6) 0%,transparent 25%)")}
<div class="glassd" style="position:absolute;left:96px;top:54px;width:520px;height:972px;border-radius:32px;background:rgba(22,24,30,.8);padding:18px;box-sizing:border-box;display:flex;flex-direction:column;gap:6px">
  <div style="display:flex;justify-content:space-between;padding:8px 12px"><span style="font-size:28px;font-weight:700">Sports</span><span class="meta">‹ category ›</span></div>{rows}
</div>
<div class="glassd" style="position:absolute;left:656px;right:96px;bottom:54px;height:150px;border-radius:32px;background:rgba(22,24,30,.8);display:flex;align-items:center;gap:26px;padding:0 34px;box-sizing:border-box">
  <div class="logo" style="width:108px;height:72px;background:{ch[2]};font-size:28px">{mono(ch[1])}</div>
  <div style="flex:1;display:flex;flex-direction:column;gap:8px"><div style="display:flex;gap:14px;align-items:center"><span style="font-size:32px;font-weight:700">{ch[0]} {ch[1]}</span><span class="live">LIVE</span></div>
  <div style="font-size:26px">{ch[3]} <span style="color:#C4C7CE">· until 09:45 · then {ch[6]}</span></div></div>
  <div class="btn g" style="height:60px">{icon('audio',26)}Audio</div>
</div>
{ann(656,200,"◆ ← opens the channel list on the current channel (103) · ↑↓ browse · OK switches · ← → category")}
{ann(656,250,"Overlay hidden: ▲▼ zap · OK info bar · ☰ audio")}
{safe()}
"""

# ---------------------------------------------------------------- assembly
LAYOUTS = [
    dict(key="a", file="01-tabs-rows", name="A · Tabs + rows",
         screens=[("Home", a_home), ("Home D-pad path", a_path), ("Live TV", a_live), ("Movie detail", a_detail), ("Player overlay", a_player)]),
    dict(key="b", file="02-side-rail", name="B · Side rail",
         screens=[("Home", b_home_main), ("Home D-pad path", b_path), ("Live TV", b_live), ("Movie detail", b_detail), ("Player overlay", b_player)]),
    dict(key="c", file="03-top-shelf", name="C · Top Shelf",
         screens=[("Home", c_home_main), ("Home D-pad path", c_path), ("Live TV", c_live), ("Movie detail", c_detail), ("Player overlay", c_player)]),
    dict(key="d", file="04-live-first", name="D · Live-first",
         screens=[("Home", d_home_main), ("Home D-pad path", d_path), ("Live TV", d_live), ("Movie detail", d_detail), ("Player overlay", d_player)]),
]
FONTS = "family=Inter:wght@400;500;600;700;800"

def main():
    for i, L in enumerate(LAYOUTS, 1):
        d = dict(name=L["name"], css=CSS, fonts=FONTS, screens=L["screens"])
        html = D.standalone(d, i).replace(f"JBOS direction {i}", f"JBOS Glass layout")
        with open(os.path.join(HERE, L["file"] + ".html"), "w") as f:
            f.write(html)
    if "--canvas" in sys.argv:
        root = sys.argv[sys.argv.index("--canvas") + 1]
        os.makedirs(os.path.join(root, "project"), exist_ok=True)
        boards, order, notes = {}, [], {}
        W, H, GX, GY = 1920, 1080, 80, 420
        for r, L in enumerate(LAYOUTS):
            y = r * (H + GY)
            notes[f"l{L['key']}"] = {"x": 0, "y": y - 250, "text": L["name"], "kind": "title1", "maxW": 5 * W + 4 * GX, "page": "layouts"}
            d = dict(name=L["name"], css=CSS, fonts=FONTS)
            for c, (title, fn) in enumerate(L["screens"]):
                p = f"layout-{L['key']}-{title.lower().replace(' ', '-')}.dc.html"
                boards[p] = {"x": c * (W + GX), "y": y, "w": W, "h": H, "title": f"{L['name']} · {title}", "page": "layouts"}
                order.append(p)
                with open(os.path.join(root, "project", p), "w") as f:
                    f.write(D.dc_file(d, title, fn))
        with open(os.path.join(root, "boards.json"), "w") as f:
            json.dump({"boards": boards, "order": order, "notes": notes}, f, indent=1)
        print("\n".join(order))

if __name__ == "__main__":
    main()
