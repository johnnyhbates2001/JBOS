#!/usr/bin/env python3
"""
The chosen mix: B's side rail as the base, VOD-first Home with a small live preview,
A-style and D-style Live TV inside the rail, B's split detail, A's player.

  python3 design/mix/_generate.py             -> design/mix/rail-mix.html
  python3 design/mix/_generate.py --canvas D  -> also D/project/mix-*.dc.html + D/mix-boards.json
"""
import importlib.util, json, os, sys

HERE = os.path.dirname(os.path.abspath(__file__))
_spec = importlib.util.spec_from_file_location("layouts", os.path.join(HERE, "..", "layouts", "_generate.py"))
L = importlib.util.module_from_spec(_spec); _spec.loader.exec_module(L)
D = L.D
art, icon, MOVIES, CHANNELS, CATS, mono = D.art, D.icon, D.MOVIES, D.CHANNELS, D.CATS, D.mono
safe, ann, ring = D.safe, D.ann, D.ring
b_rail, cw_row, app_row, paths, step, legend, scrim = L.b_rail, L.cw_row, L.app_row, L.paths, L.step, L.legend, L.scrim
FAV, CH_ART, sheen = L.FAV, L.CH_ART, L.sheen
X = 232  # content starts right of the collapsed rail

def clock():
    return '<div style="position:absolute;right:96px;top:54px;font-size:30px;font-weight:600;font-variant-numeric:tabular-nums;z-index:5">20:41</div>'

# ---------------------------------------------------------------- Home
def live_row(focus=None):
    ch = FAV[0]
    f = focus == 0
    prev = (f'<div class="card{" f" if f else ""}" style="width:400px;height:225px">'
            f'<div class="fill" style="{art(CH_ART[ch[0]])}"></div>'
            f'<div class="fill" style="background:linear-gradient(0deg,rgba(0,0,0,.75),transparent 55%)"></div>'
            f'<div class="live" style="position:absolute;left:16px;top:16px">LIVE</div>'
            f'<div style="position:absolute;right:16px;top:16px;display:flex;align-items:center;gap:6px;font-size:22px;font-weight:600;background:rgba(0,0,0,.45);border-radius:8px;padding:3px 10px">{icon("play",18)}Preview</div>'
            f'<div style="position:absolute;left:18px;right:18px;bottom:22px;display:flex;align-items:center;gap:12px">'
            f'<div class="logo" style="width:60px;height:40px;background:{ch[2]};font-size:18px">{mono(ch[1])}</div>'
            f'<div style="display:flex;flex-direction:column"><span style="font-size:24px;font-weight:700">{ch[3]}</span><span style="font-size:22px;color:#D9DBE0">{ch[0]} · last watched</span></div></div>'
            f'<div class="prog" style="bottom:10px"><i style="width:{ch[5]}%"></i></div>{sheen(f)}</div>')
    favs = ""
    for c in FAV[1:6]:
        favs += (f'<div class="card" style="width:260px;height:146px"><div class="fill" style="{art(CH_ART[c[0]])}"></div>'
                 f'<div class="fill" style="background:linear-gradient(0deg,rgba(0,0,0,.65),transparent 60%)"></div>'
                 f'<div class="logo" style="position:absolute;left:12px;top:12px;width:56px;height:38px;background:{c[2]};font-size:18px">{mono(c[1])}</div>'
                 f'<div style="position:absolute;left:14px;right:14px;bottom:20px;font-size:24px;font-weight:700">{c[1]}</div>'
                 f'<div class="prog" style="bottom:9px;left:14px;right:14px"><i style="width:{c[5]}%"></i></div></div>')
    return f'<div style="display:flex;gap:28px;align-items:center">{prev}{favs}</div>'

def home(path=False):
    m = MOVIES[0]
    return f"""
<div class="blur" style="{art(m['a'])}"></div>{scrim("rgba(10,11,14,.6)")}
{b_rail(path, "Home", "Home" if path else None)}
{clock()}
<div class="card" style="position:absolute;left:{X + (268 if path else 0)}px;top:54px;width:{1422 - (268 if path else 0)}px;height:280px;border-radius:32px">
  <div class="fill" style="{art(m['a'])}"></div>
  <div class="fill" style="background:linear-gradient(90deg,rgba(10,11,14,.85) 0%,rgba(10,11,14,.3) 55%,transparent 80%)"></div>
  <div style="position:absolute;left:44px;top:36px;display:flex;flex-direction:column;gap:10px;width:760px">
    <div class="meta" style="color:#E4E6EA">New in Movies</div>
    <div style="font-size:68px;font-weight:700;line-height:1;letter-spacing:-.02em">{m['t']}</div>
    <div class="meta">{m['y']} · {m['g']} · {m['r']}</div>
    <div style="display:flex;gap:18px;margin-top:6px"><div class="btn g" style="height:60px;font-size:26px">{icon('play',22)}Play</div><div class="btn g" style="height:60px;font-size:26px">More info</div></div>
  </div>
  <div style="position:absolute;right:28px;bottom:24px;display:flex;gap:10px"><i style="width:26px;height:10px;border-radius:5px;background:#fff"></i><i style="width:10px;height:10px;border-radius:5px;background:rgba(255,255,255,.45)"></i><i style="width:10px;height:10px;border-radius:5px;background:rgba(255,255,255,.45)"></i></div>
</div>
<div style="position:absolute;left:{X + (268 if path else 0)}px;top:0;right:0;bottom:0">
  <h2 class="rowh" style="position:absolute;left:0;top:362px">Continue watching</h2>
  <div style="position:absolute;left:0;top:414px">{cw_row(300, 169, 6, focus=None if path else 0)}</div>
  <div style="position:absolute;left:0;top:600px;display:flex;gap:14px;align-items:baseline;{"opacity:0" if path else ""}"><span style="font-size:26px;font-weight:600">Saltwater Kings</span><span class="meta">48 min left</span></div>
  <h2 class="rowh" style="position:absolute;left:0;top:644px">Live now</h2>
  <div style="position:absolute;left:0;top:692px">{live_row()}</div>
  <div style="position:absolute;left:0;top:946px">{app_row(212, 72, 7, horizontal=True)}</div>
</div>
{safe()}
"""

def home_main():
    return home() + ann(1180, 368, "◆ Initial focus: first Continue watching card · ← opens the rail") \
        + ann(780, 650, "Live preview plays muted only while focused (debounced 600 ms); otherwise a still frame")

def home_path():
    rows = [("Continue a film / episode", "OK", 1), ("Last live channel", "↓ OK", 2), ("Other favourite channel", "↓ →… OK", "3+"),
            ("Launch an app", "↓ ↓ OK", 3), ("Live · Movies · Series · Settings", "← then ↓ · ↓↓ · ↓↓↓ · ↓×5", "2·3·4·6")]
    cx = X + 268
    return home(path=True) + paths([
        [(cx + 150, 480), (470, 480), (470, 215), (430, 215)],
        [(150, 250), (150, 300)], [(150, 330), (150, 380)],
        [(240, 420), (240, 960)],
        [(cx + 150, 586), (cx + 150, 690)],
        [(cx + 120, 920), (cx + 120, 948)],
    ]) + step(cx + 150, 498, "S") + step(380, 214, "1") + step(380, 300, "2") + step(380, 386, "3") + step(380, 990, "6") \
        + step(cx + 330, 770, "1") + step(cx + 200, 990, "2") \
        + legend(1150, 64, 674, "Rail mix · Home", "first Continue watching card", rows) \
        + ann(cx, 1036, "Rail open: content slides right; focus lands on the current section")

# ---------------------------------------------------------------- Live (A-style list)
def view_switch(sel):
    t = "".join(f'<div class="tab{" sel" if v == sel else ""}" style="height:48px;font-size:24px;padding:0 22px">{v}</div>' for v in ["List", "Guide"])
    return f'<div class="tabs glass" style="position:absolute;right:236px;top:50px;padding:6px">{t}</div>'

def live_list():
    cats = ""
    for i, (c, n) in enumerate(CATS):
        st = "background:rgba(255,255,255,.2);color:#fff" if i == 1 else "color:#D3D5DA"
        cats += f'<div style="height:62px;border-radius:14px;padding:0 18px;display:flex;align-items:center;justify-content:space-between;font-size:27px;font-weight:600;{st}"><span>{c}</span><span style="font-size:22px;color:#AEB2BA">{n}</span></div>'
    rows = ""
    for i, ch in enumerate(CHANNELS[:7]):
        f = i == 2
        sub = "#3B3F47" if f else "#C4C7CE"
        st = "background:#FFFFFF;color:#0A0B0E;transform:scale(1.035);box-shadow:0 22px 44px rgba(0,0,0,.5);position:relative;z-index:3" if f else ""
        bar_bg, bar = ("rgba(10,11,14,.15)", "#0A0B0E") if f else ("rgba(255,255,255,.22)", "#FFFFFF")
        rows += (f'<div style="height:100px;border-radius:18px;padding:0 20px;display:flex;align-items:center;gap:18px;{st}">'
                 f'<span style="width:50px;font-size:24px;font-weight:600;color:{sub}">{ch[0]}</span>'
                 f'<div class="logo" style="width:84px;height:56px;background:{ch[2]};font-size:22px">{mono(ch[1])}</div>'
                 f'<div style="flex:1;min-width:0;display:flex;flex-direction:column;gap:6px"><div style="display:flex;justify-content:space-between"><span style="font-size:27px;font-weight:600">{ch[1]}</span><span style="font-size:22px;color:{sub}">{ch[4]}</span></div>'
                 f'<div style="display:flex;align-items:center;gap:14px"><span style="font-size:24px;color:{sub};width:220px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">{ch[3]}</span><div style="flex:1;height:6px;border-radius:3px;background:{bar_bg}"><div style="width:{ch[5]}%;height:100%;border-radius:3px;background:{bar}"></div></div></div></div></div>')
    ch = CHANNELS[2]
    return f"""
<div class="blur" style="{art(8)}"></div>{scrim("rgba(10,11,14,.58)")}
{b_rail(False, "Live")}{clock()}{view_switch("List")}
<div class="meta" style="position:absolute;left:{X}px;top:62px;font-size:30px;font-weight:700;color:#fff">Live TV</div>
<div class="glassd" style="position:absolute;left:{X}px;top:130px;width:320px;height:896px;border-radius:28px;padding:16px;box-sizing:border-box;display:flex;flex-direction:column;gap:4px">{cats}</div>
<div style="position:absolute;left:{X+348}px;top:130px;width:700px;display:flex;flex-direction:column;gap:10px">{rows}</div>
<div class="glassd" style="position:absolute;left:1316px;top:130px;width:508px;height:896px;border-radius:28px;overflow:hidden">
  <div style="position:relative;height:286px;{art(8)}"><div class="live" style="position:absolute;left:18px;top:18px">LIVE</div></div>
  <div style="padding:26px 30px;display:flex;flex-direction:column;gap:12px">
    <div class="meta" style="text-transform:uppercase;letter-spacing:.08em;font-size:22px">Now · {ch[4]}</div>
    <div style="font-size:40px;font-weight:700;line-height:1.1">{ch[3]}</div>
    <div style="height:6px;border-radius:3px;background:rgba(255,255,255,.22)"><div style="width:58%;height:100%;border-radius:3px;background:#fff"></div></div>
    <p style="margin:0;font-size:26px;line-height:1.4;color:#D9DBE0">Highland Rovers host Port Ellis in the league decider.</p>
    <div style="height:1px;background:rgba(255,255,255,.14);margin:8px 0"></div>
    <div class="meta" style="text-transform:uppercase;letter-spacing:.08em;font-size:22px">Next · {ch[7]}</div>
    <div style="font-size:30px;font-weight:600">{ch[6]}</div>
  </div>
</div>
{safe()}
{ring(X+16,208,288,66,14)}{ann(X+16,860,"◆ Initial focus: News (ringed)")}
{ann(X+348,990,"● ↑↓ channels · ← categories · ← again opens the rail · OK plays")}
{ann(1316,96,"List ↔ Guide: remembered per user")}
"""

# ---------------------------------------------------------------- Live (D-style guide)
def live_guide():
    times = ["08:30", "09:00", "09:30", "10:00"]
    col = 350
    gw = 1592 - 56 - col
    ppm = gw / 120
    sched = {101: [("08:00", "09:00", "Morning Briefing"), ("09:00", "09:30", "World Desk"), ("09:30", "10:30", "Markets Today")],
             102: [("08:30", "09:15", "Coastal Kitchens"), ("09:15", "10:00", "Tide Tables"), ("10:00", "10:30", "Harbour Lights")],
             103: [("07:45", "09:45", "Match Day Live"), ("09:45", "10:30", "Post-match")],
             104: [("07:20", "09:11", "Glass Orchard"), ("09:11", "10:58", "Paper Lanterns")],
             105: [("08:15", "09:10", "Rivers of Ice"), ("09:10", "10:05", "Night Birds"), ("10:05", "10:30", "Short Films")],
             106: [("08:40", "09:00", "Pocket Rockets"), ("09:00", "09:30", "Moss & Friends"), ("09:30", "10:30", "Story Hour")]}
    def mins(t):
        h, m = t.split(":"); return (int(h) - 8) * 60 + int(m) - 30
    rows = ""
    for c in CHANNELS[:6]:
        bl = ""
        for a, b, t in sched[c[0]]:
            s, e = max(mins(a), 0), min(mins(b), 120)
            f = c[0] == 103 and t == "Match Day Live"
            st = "background:#FFFFFF;color:#0A0B0E;transform:scale(1.03);box-shadow:0 16px 36px rgba(0,0,0,.5);z-index:3" if f else "background:rgba(255,255,255,.1)"
            bl += (f'<div style="position:absolute;left:{s*ppm:.0f}px;top:5px;width:{(e-s)*ppm-8:.0f}px;height:66px;border-radius:14px;padding:0 16px;box-sizing:border-box;display:flex;flex-direction:column;justify-content:center;overflow:hidden;{st}">'
                   f'<div style="font-size:24px;font-weight:600;white-space:nowrap">{t}</div><div style="font-size:20px;opacity:.7">{a} – {b}</div></div>')
        rows += (f'<div style="position:relative;height:76px;display:flex"><div style="width:{col}px;display:flex;align-items:center;gap:14px;flex:none">'
                 f'<div class="logo" style="width:64px;height:42px;background:{c[2]};font-size:18px">{mono(c[1])}</div><span style="font-size:24px;font-weight:600">{c[0]} {c[1]}</span></div>'
                 f'<div style="position:relative;flex:1">{bl}</div></div>')
    th = "".join(f'<div class="meta" style="position:absolute;left:{col + i*30*ppm:.0f}px;top:0">{t}</div>' for i, t in enumerate(times))
    pills = "".join(f'<div class="tab{" sel" if c == "Sports" else ""}" style="height:48px;font-size:24px;padding:0 20px">{c}</div>' for c, _ in CATS[:7])
    ch = CHANNELS[2]
    return f"""
<div class="blur" style="{art(8)}"></div>{scrim("rgba(10,11,14,.6)")}
{b_rail(False, "Live")}{clock()}
<div class="meta" style="position:absolute;left:{X}px;top:62px;font-size:30px;font-weight:700;color:#fff">Live TV</div>
<div class="card" style="position:absolute;left:{X}px;top:130px;width:480px;height:270px;border-radius:24px"><div class="fill" style="{art(8)}"></div><div class="live" style="position:absolute;left:16px;top:16px">LIVE</div></div>
<div style="position:absolute;left:{X+516}px;top:136px;width:1076px;display:flex;flex-direction:column;gap:10px">
  <div class="meta" style="color:#E4E6EA">{ch[0]} · {ch[1]} · {ch[4]}</div>
  <div style="font-size:56px;font-weight:700;line-height:1.05">{ch[3]}</div>
  <p style="margin:0;font-size:28px;line-height:1.4;color:#D9DBE0">Highland Rovers host Port Ellis in the league decider, with full coverage from the touchline.</p>
  <div class="meta">Next {ch[7]} · {ch[6]}</div>
</div>
<div class="tabs glass" style="position:absolute;left:{X}px;top:424px;padding:6px">{pills}</div>
<div class="glassd" style="position:absolute;left:{X}px;top:500px;width:1592px;height:526px;border-radius:28px;padding:18px 28px;box-sizing:border-box">
  <div style="position:relative;height:32px">{th}</div>
  <div style="display:flex;flex-direction:column">{rows}</div>
  <div style="position:absolute;left:{28+col+11*ppm:.0f}px;top:46px;width:2px;height:462px;background:#FFFFFF;opacity:.7"></div>
</div>
{safe()}
{ann(X+516,362,"◆ Initial focus: now, on the last channel watched · ↑↓ channel · ← → time · OK plays")}
{ann(1080,430,"↑ from the top row: category pills · ← from the first column: rail")}
"""

# ---------------------------------------------------------------- Detail (B) and players (A)
def detail():
    return D.g_detail()

def player_film():
    return D.g_player()

def player_live():
    ch = CHANNELS[2]
    btns = ""
    for ic, t, f in [("tv", "Guide", True), ("audio", "Audio", False), ("info", "Info", False)]:
        btns += f'<div class="btn {"f" if f else "g"}" style="height:64px">{icon(ic,26)}{t}</div>'
    return f"""
<div class="fill" style="{art(8)}"></div>
{scrim("linear-gradient(0deg,rgba(0,0,0,.78) 0%,rgba(0,0,0,.3) 30%,transparent 48%),linear-gradient(180deg,rgba(0,0,0,.45) 0%,transparent 18%)")}
<div style="position:absolute;right:96px;top:66px;font-size:30px;font-weight:600">20:41</div>
<div class="glassd" style="position:absolute;left:96px;right:96px;bottom:54px;height:232px;border-radius:32px;padding:30px 40px;box-sizing:border-box;display:flex;flex-direction:column;gap:22px;background:rgba(22,24,30,.72)">
  <div style="display:flex;align-items:center;gap:24px">
    <div style="font-size:48px;font-weight:700;font-variant-numeric:tabular-nums;width:100px">{ch[0]}</div>
    <div class="logo" style="width:108px;height:72px;background:{ch[2]};font-size:28px">{mono(ch[1])}</div>
    <div style="flex:1;display:flex;flex-direction:column;gap:6px"><div style="display:flex;gap:14px;align-items:center"><span style="font-size:34px;font-weight:700">{ch[1]}</span><span class="live">LIVE</span></div>
      <div style="font-size:26px">Now <b>{ch[3]}</b> <span style="color:#C4C7CE">· {ch[4]} · then {ch[6]}</span></div></div>
    <div style="display:flex;gap:18px">{btns}</div>
  </div>
  <div style="display:flex;align-items:center;gap:20px;font-size:24px;color:#C4C7CE;font-variant-numeric:tabular-nums"><span>07:45</span><div style="flex:1;height:8px;border-radius:4px;background:rgba(255,255,255,.22)"><div style="width:58%;height:100%;border-radius:4px;background:#fff"></div></div><span>09:45</span></div>
</div>
{ann(96,180,"Overlay hidden: ▲▼ or CH± zap (this bar flashes) · OK shows it with buttons · ☰ audio")}
{ann(1240,690,"◆ Focus: Guide · ← → buttons · ↑ hides")}
{safe()}
"""

SCREENS = [("Home", home_main), ("Home D-pad path", home_path), ("Live TV", live_guide),
           ("Movie detail", detail), ("Player · film", player_film), ("Player · live", player_live)]
NAME = "Rail mix"

def main():
    d = dict(name=NAME, css=L.CSS, fonts=L.FONTS, screens=SCREENS)
    with open(os.path.join(HERE, "rail-mix.html"), "w") as f:
        f.write(D.standalone(d, 1).replace("JBOS direction 1", "JBOS layout"))
    if "--canvas" in sys.argv:
        root = sys.argv[sys.argv.index("--canvas") + 1]
        boards, order = {}, []
        for c, (title, fn) in enumerate(SCREENS):
            p = "mix-live-tv-guide.dc.html" if title == "Live TV" else f"mix-{title.lower().replace(' · ', '-').replace(' ', '-')}.dc.html"
            col, row = c % 4, c // 4
            boards[p] = {"x": col * 2000, "y": row * 1500, "w": 1920, "h": 1080, "title": f"{NAME} · {title}", "page": "mix"}
            order.append(p)
            with open(os.path.join(root, "project", p), "w") as f:
                f.write(D.dc_file(d, title, fn))
        notes = {"m1": {"x": 0, "y": -250, "text": "Rail mix · B's rail, VOD-first Home with a small live preview, guide Live TV, A's detail and player", "kind": "title1", "maxW": 7920, "page": "mix"}}
        with open(os.path.join(root, "mix-boards.json"), "w") as f:
            json.dump({"boards": boards, "order": order, "notes": notes}, f, indent=1)
        print("\n".join(order))

if __name__ == "__main__":
    main()
