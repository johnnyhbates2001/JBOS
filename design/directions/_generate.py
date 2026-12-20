#!/usr/bin/env python3
"""
Generates the three JBOS redesign direction mockups.

  python3 design/directions/_generate.py            -> design/directions/0N-*.html (one file per direction)
  python3 design/directions/_generate.py --canvas D  -> also writes D/project/*.dc.html + canvas.json

Every screen is a 1920x1080 TV frame. All content is made up; posters are CSS gradients.
"""
import json, os, sys, datetime

HERE = os.path.dirname(os.path.abspath(__file__))

# ---------------------------------------------------------------- shared content
def rgba(h, a):
    h = h.lstrip('#')
    return f"rgba({int(h[0:2],16)},{int(h[2:4],16)},{int(h[4:6],16)},{a})"

ART = [  # (top, bottom, light, shape)
    ("#1d2b53", "#7e2553", "#ffae6b", "sun"),     # 0 Night Ferry
    ("#0b3d4f", "#1f7a8c", "#e0fbfc", "ridge"),   # 1 Saltwater Kings
    ("#2b1b3d", "#6c3a8c", "#f2c1d1", "orb"),     # 2 Paper Lanterns
    ("#3a1f0f", "#a0522d", "#ffd28a", "sun"),     # 3 Hollow Peak
    ("#102a1e", "#2f6b4f", "#c9f2c7", "ridge"),   # 4 Glass Orchard
    ("#14141f", "#3d3d6b", "#9fa8ff", "bands"),   # 5 The Cartographer
    ("#40121a", "#a3283d", "#ffb3a7", "orb"),     # 6 Northbound
    ("#1a2a33", "#4f6d7a", "#f4d58d", "bands"),   # 7 Kestrel Street
    ("#0f2027", "#2c5364", "#8fd3ff", "sun"),     # 8 sports
    ("#2d1e2f", "#5e3b5e", "#ffcf99", "ridge"),   # 9 docs
]

def art(i):
    t, b, l, s = ART[i % len(ART)]
    if s == "sun":
        return (f"background:radial-gradient(circle at 68% 36%, {l} 0 9%, {rgba(l,.28)} 9.5% 16%, transparent 17%),"
                f"linear-gradient(172deg, transparent 0 63%, rgba(0,0,0,.42) 63.3%),"
                f"linear-gradient(196deg, transparent 0 71%, rgba(0,0,0,.6) 71.3%),"
                f"linear-gradient(180deg, {t} 0%, {b} 72%, {l} 130%)")
    if s == "ridge":
        return (f"background:linear-gradient(160deg, transparent 0 50%, rgba(0,0,0,.32) 50.3%),"
                f"linear-gradient(208deg, transparent 0 60%, rgba(0,0,0,.5) 60.3%),"
                f"radial-gradient(ellipse at 28% 18%, {rgba(l,.75)} 0%, transparent 42%),"
                f"linear-gradient(180deg, {b} 0%, {t} 100%)")
    if s == "orb":
        return (f"background:radial-gradient(circle at 50% 44%, {l} 0 7%, {rgba(l,.35)} 13%, transparent 38%),"
                f"radial-gradient(circle at 50% 44%, {b} 0%, {t} 72%)")
    return (f"background:repeating-linear-gradient(180deg, rgba(255,255,255,.07) 0 2px, transparent 2px 26px),"
            f"radial-gradient(ellipse at 75% 30%, {rgba(l,.55)} 0%, transparent 50%),"
            f"linear-gradient(135deg, {t} 0%, {b} 70%)")

MOVIES = [
    dict(t="Night Ferry", y=2025, g="Drama", r="1h 54m", c="12", a=0,
         s="A night-shift ferry pilot and a stranded stranger cross the same strait, and the same past, before dawn."),
    dict(t="Saltwater Kings", y=2024, g="Adventure", r="2h 08m", c="12", a=1,
         s="Three estranged brothers race a storm season to salvage their father's last boat."),
    dict(t="Paper Lanterns", y=2023, g="Romance", r="1h 47m", c="PG", a=2, s=""),
    dict(t="Hollow Peak", y=2025, g="Thriller", r="1h 59m", c="15", a=3, s=""),
    dict(t="Glass Orchard", y=2022, g="Mystery", r="1h 51m", c="12", a=4, s=""),
    dict(t="The Cartographer", y=2024, g="Drama", r="2h 02m", c="12", a=5, s=""),
    dict(t="Northbound", y=2023, g="Road movie", r="1h 39m", c="15", a=6, s=""),
    dict(t="Kestrel Street", y=2021, g="Comedy", r="1h 33m", c="12", a=7, s=""),
]

CHANNELS = [  # num, name, mono colour, now, now time, progress %, next, next time, art
    (101, "Northline News", "#3B6FE0", "Morning Briefing", "08:00 – 09:00", 64, "World Desk", "09:00"),
    (102, "Harbor One", "#1E9C8A", "Coastal Kitchens", "08:30 – 09:15", 30, "Tide Tables", "09:15"),
    (103, "Summit Sports", "#E0563B", "Match Day Live", "07:45 – 09:45", 58, "Post-match", "09:45"),
    (104, "Velvet Cinema", "#8A4FD6", "Glass Orchard", "07:20 – 09:11", 81, "Paper Lanterns", "09:11"),
    (105, "Atlas Docs", "#A87A1A", "Rivers of Ice", "08:15 – 09:10", 47, "Night Birds", "09:10"),
    (106, "Kite Kids", "#1F7FB0", "Pocket Rockets", "08:40 – 09:00", 66, "Moss & Friends", "09:00"),
    (107, "Riverside Music", "#D64F8A", "Morning Mix", "06:00 – 10:00", 61, "Studio Live", "10:00"),
    (108, "Orbit Science", "#4F9E4A", "Deep Field", "08:00 – 09:00", 64, "Lab Notes", "09:00"),
]
CATS = [("All channels", 412), ("News", 48), ("Sports", 63), ("Movies", 37), ("Kids", 22), ("Documentary", 31), ("Music", 19), ("Regional", 74)]
APPS = [("Music", "music", "#E0563B"), ("Photos", "photo", "#2FA4D9"), ("Browser", "globe", "#3B6FE0"),
        ("Files", "folder", "#C9962B"), ("Podcasts", "mic", "#8A4FD6"), ("Weather", "cloud", "#1E9C8A"), ("Radio", "radio", "#D64F8A")]

def mono(name):
    return "".join(w[0] for w in name.split()[:2]).upper()

# ---------------------------------------------------------------- icons (stroke SVG)
ICONS = {
    "play": '<path d="M7 4.5v15l12.5-7.5z" fill="currentColor" stroke="none"/>',
    "pause": '<rect x="6" y="4.5" width="4" height="15" rx="1" fill="currentColor" stroke="none"/><rect x="14" y="4.5" width="4" height="15" rx="1" fill="currentColor" stroke="none"/>',
    "back": '<path d="M4 12a8 8 0 1 0 2.4-5.7"/><path d="M4 4.5V9h4.5"/>',
    "fwd": '<path d="M20 12a8 8 0 1 1-2.4-5.7"/><path d="M20 4.5V9h-4.5"/>',
    "search": '<circle cx="11" cy="11" r="6.5"/><path d="M16 16l4.5 4.5"/>',
    "settings": '<path d="M4 7h10M18 7h2M4 17h4M12 17h8"/><circle cx="16" cy="7" r="2"/><circle cx="10" cy="17" r="2"/>',
    "audio": '<path d="M4 10v4M8 7v10M12 4v16M16 8v8M20 11v2"/>',
    "music": '<path d="M9 18V5.5l10-2V16"/><circle cx="6.5" cy="18" r="2.5"/><circle cx="16.5" cy="16" r="2.5"/>',
    "photo": '<rect x="3.5" y="5" width="17" height="14" rx="2.5"/><path d="M3.5 16l5-5 4 4 3-3 5 5"/><circle cx="15.5" cy="9" r="1.5"/>',
    "globe": '<circle cx="12" cy="12" r="8.5"/><path d="M3.5 12h17M12 3.5c2.6 2.5 3.8 5.3 3.8 8.5s-1.2 6-3.8 8.5c-2.6-2.5-3.8-5.3-3.8-8.5s1.2-6 3.8-8.5z"/>',
    "folder": '<path d="M3.5 7.5a2 2 0 0 1 2-2h4l2 2.5h7a2 2 0 0 1 2 2v7.5a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z"/>',
    "mic": '<rect x="9" y="3.5" width="6" height="11" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5"/>',
    "cloud": '<path d="M7 18.5h10a4 4 0 0 0 .6-8 5.5 5.5 0 0 0-10.6 1.3A3.4 3.4 0 0 0 7 18.5z"/>',
    "radio": '<rect x="3.5" y="8" width="17" height="11.5" rx="2.5"/><path d="M7 8l9-4.5"/><circle cx="15.5" cy="13.75" r="2.5"/><path d="M6.5 12h3M6.5 15.5h3"/>',
    "info": '<circle cx="12" cy="12" r="8.5"/><path d="M12 11v5.5M12 7.8v.2"/>',
    "check": '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    "plus": '<path d="M12 5v14M5 12h14"/>',
}

def icon(name, size=32, sw=2.0, color="currentColor"):
    return (f'<svg aria-hidden="true" width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" '
            f'stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round" style="flex:none">{ICONS[name]}</svg>')

# ---------------------------------------------------------------- shared annotation CSS
NOTES_CSS = """
.ann{position:absolute;z-index:60;background:#FFD60A;color:#141414;font:600 20px/1.25 Inter,system-ui,sans-serif;padding:7px 12px;border-radius:8px;white-space:nowrap;box-shadow:0 4px 14px rgba(0,0,0,.4)}
.ring{position:absolute;z-index:59;border:3px dashed #FFD60A;pointer-events:none}
.safe{position:absolute;left:96px;top:54px;right:96px;bottom:54px;border:1px dashed rgba(255,255,255,.22);pointer-events:none;z-index:58}
.safe span{position:absolute;left:50%;top:-30px;transform:translateX(-50%);font:500 16px Inter,sans-serif;color:rgba(255,255,255,.45)}
.hideNotes .ann,.hideNotes .ring,.hideNotes .safe{display:none}
"""

def safe():
    return '<div class="safe"><span>title-safe area (5% overscan)</span></div>'

def ann(x, y, text):
    return f'<div class="ann" style="left:{x}px;top:{y}px">{text}</div>'

def ring(x, y, w, h, r=16):
    return f'<div class="ring" style="left:{x}px;top:{y}px;width:{w}px;height:{h}px;border-radius:{r}px"></div>'

# ================================================================ DIRECTION 1: GLASS
G_CSS = """
.tv{position:relative;width:1920px;height:1080px;overflow:hidden;background:#0A0B0E;color:#F5F5F7;font-family:Inter,system-ui,sans-serif}
.fill{position:absolute;inset:0}
.blur{position:absolute;inset:-80px;filter:blur(56px) saturate(1.3)}
.glass{background:rgba(255,255,255,.10);border:1px solid rgba(255,255,255,.16);box-shadow:inset 0 1px 0 rgba(255,255,255,.16)}
.glassd{background:rgba(22,24,30,.55);border:1px solid rgba(255,255,255,.12);box-shadow:inset 0 1px 0 rgba(255,255,255,.12)}
.tabs{display:flex;gap:4px;padding:8px;border-radius:999px;align-items:center}
.tab{height:56px;padding:0 30px;border-radius:999px;font-size:28px;font-weight:600;color:#D3D5DA;display:flex;align-items:center;gap:10px}
.tab.sel{background:rgba(255,255,255,.22);color:#FFFFFF}
.tab.foc{background:#FFFFFF;color:#0A0B0E;transform:scale(1.08);box-shadow:0 12px 30px rgba(0,0,0,.45)}
.btn{display:inline-flex;align-items:center;gap:14px;height:72px;padding:0 40px;border-radius:999px;font-size:28px;font-weight:600;white-space:nowrap}
.btn.g{background:rgba(255,255,255,.16);border:1px solid rgba(255,255,255,.2);color:#FFFFFF}
.btn.f{background:#FFFFFF;color:#0A0B0E;transform:scale(1.08);box-shadow:0 18px 40px rgba(0,0,0,.5)}
.card{position:relative;border-radius:16px;overflow:hidden;flex:none;box-shadow:0 8px 20px rgba(0,0,0,.35)}
.card.f{transform:translateY(-12px) scale(1.1);box-shadow:0 36px 64px rgba(0,0,0,.65);z-index:3}
.sheen{position:absolute;inset:0;background:linear-gradient(118deg,rgba(255,255,255,.34) 0%,rgba(255,255,255,.06) 30%,rgba(255,255,255,0) 46%)}
.prog{position:absolute;left:18px;right:18px;bottom:16px;height:6px;border-radius:3px;background:rgba(255,255,255,.32)}
.prog i{display:block;height:100%;border-radius:3px;background:#FFFFFF}
.ptitle{position:absolute;left:20px;right:20px;bottom:20px;font-size:26px;font-weight:800;letter-spacing:.04em;text-transform:uppercase;color:rgba(255,255,255,.94);text-shadow:0 2px 12px rgba(0,0,0,.5);line-height:1.05}
.rowh{font-size:32px;font-weight:600;color:#F5F5F7;margin:0}
.meta{font-size:24px;color:#C4C7CE;font-weight:500}
.live{display:inline-flex;align-items:center;gap:8px;font-size:22px;font-weight:700;letter-spacing:.06em;color:#FFFFFF;background:#E5443A;border-radius:8px;padding:4px 10px}
.chip{font-size:22px;font-weight:600;color:#E4E6EA;border:1.5px solid rgba(255,255,255,.4);border-radius:6px;padding:2px 9px}
.logo{display:flex;align-items:center;justify-content:center;font-weight:800;color:#fff;border-radius:12px;flex:none}
.sw{width:100%;height:84px;border-radius:14px;border:1px solid rgba(255,255,255,.18)}
.spec h3{font-size:22px;font-weight:700;letter-spacing:.08em;text-transform:uppercase;color:#9EA3AD;margin:0 0 12px}
.spec p,.spec li{font-size:21px;line-height:1.45;color:#D9DBE0;margin:0}
.spec ul{margin:0;padding-left:22px;display:flex;flex-direction:column;gap:6px}
"""

def g_tabbar(sel="Home", foc=None):
    items = ""
    for name in ["Home", "Live", "Movies", "Series"]:
        cls = "tab" + (" foc" if name == foc else " sel" if name == sel else "")
        items += f'<div class="{cls}">{name}</div>'
    for ic, label in [("search", "Search"), ("settings", "Settings")]:
        cls = "tab" + (" foc" if label == foc else " sel" if label == sel else "")
        items += f'<div class="{cls}" aria-label="{label}" style="padding:0 20px">{icon(ic, 30, 2.2)}</div>'
    return (f'<div style="position:absolute;left:96px;top:54px;right:96px;height:72px;display:flex;align-items:center;justify-content:space-between;z-index:10">'
            f'<div style="font-size:30px;font-weight:800;letter-spacing:.14em">JBOS</div>'
            f'<div class="tabs glass">{items}</div>'
            f'<div style="font-size:30px;font-weight:600;font-variant-numeric:tabular-nums">20:41</div></div>')

def g_home():
    m = MOVIES[0]
    cw = [(MOVIES[1], "48 min left", 62, False), (None, CHANNELS[2], 58, True), (MOVIES[2], "1 h 12 min left", 25, False),
          (None, CHANNELS[0], 64, True), (MOVIES[5], "22 min left", 84, False)]
    cards = ""
    for i, item in enumerate(cw):
        f = i == 0
        if item[0] is None:
            ch = item[1]
            inner = (f'<div class="fill" style="{art(8 if ch[0]==103 else 7)}"></div>'
                     f'<div style="position:absolute;left:20px;top:18px" class="live">LIVE</div>'
                     f'<div class="ptitle">{ch[1]}</div><div class="prog"><i style="width:{ch[5]}%"></i></div>')
        else:
            mv = item[0]
            inner = (f'<div class="fill" style="{art(mv["a"])}"></div><div class="ptitle">{mv["t"]}</div>'
                     f'<div class="prog"><i style="width:{item[2]}%"></i></div>')
        cards += f'<div class="card{" f" if f else ""}" style="width:400px;height:225px">{inner}{'<div class="sheen"></div>' if f else ""}</div>'
    apps = ""
    for name, ic, col in APPS:
        apps += (f'<div class="card glass" style="width:200px;height:108px;display:flex;flex-direction:column;justify-content:center;align-items:center;gap:6px;'
                 f'background:linear-gradient(160deg,{rgba(col,.55)},{rgba(col,.22)})">{icon(ic, 40, 2)}<div style="font-size:24px;font-weight:600">{name}</div></div>')
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
<div class="fill" style="background:linear-gradient(90deg,rgba(10,11,14,.82) 0%,rgba(10,11,14,.3) 48%,transparent 70%),linear-gradient(180deg,rgba(10,11,14,.35) 0%,transparent 18%,transparent 34%,rgba(10,11,14,.78) 52%,#0A0B0E 74%)"></div>
{g_tabbar("Home")}
<div style="position:absolute;left:96px;top:150px;width:1000px;display:flex;flex-direction:column;gap:14px">
  <div class="meta" style="color:#E4E6EA;letter-spacing:.04em">Featured movie</div>
  <h1 style="margin:0;font-size:96px;line-height:1;font-weight:700;letter-spacing:-.02em">{m['t']}</h1>
  <div style="display:flex;gap:14px;align-items:center" class="meta">{m['y']} · {m['g']} · {m['r']} <span class="chip">{m['c']}</span><span class="chip">HD</span></div>
  <p style="margin:0;font-size:28px;line-height:1.35;color:#E4E6EA;width:900px">{m['s']}</p>
  <div style="display:flex;gap:24px;margin-top:14px"><div class="btn g">{icon('play',26)}Play</div><div class="btn g">{icon('info',28)}More info</div></div>
</div>
<div style="position:absolute;right:96px;top:470px;display:flex;gap:10px">
  <i style="width:28px;height:10px;border-radius:5px;background:#fff"></i><i style="width:10px;height:10px;border-radius:5px;background:rgba(255,255,255,.4)"></i><i style="width:10px;height:10px;border-radius:5px;background:rgba(255,255,255,.4)"></i><i style="width:10px;height:10px;border-radius:5px;background:rgba(255,255,255,.4)"></i>
</div>
<h2 class="rowh" style="position:absolute;left:96px;top:548px">Continue watching</h2>
<div style="position:absolute;left:96px;top:628px;display:flex;gap:40px">{cards}</div>
<div style="position:absolute;left:96px;top:866px;display:flex;gap:16px;align-items:baseline"><span style="font-size:28px;font-weight:600">Saltwater Kings</span><span class="meta">48 min left</span></div>
<div style="position:absolute;left:96px;top:916px;display:flex;gap:32px">{apps}</div>
{safe()}
{ring(600,58,154,64,999)}{ann(560,134,"◆ Initial focus: selected tab (Home)")}
{ann(500,552,"● Shown focused · ← → within row · ↑ hero Play · ↓ apps · OK opens")}
"""

def g_live():
    sel_cat = 1
    cats = ""
    for i, (c, n) in enumerate(CATS):
        st = "background:rgba(255,255,255,.2);color:#fff" if i == sel_cat else "color:#D3D5DA"
        cats += f'<div style="height:64px;border-radius:14px;padding:0 20px;display:flex;align-items:center;justify-content:space-between;font-size:28px;font-weight:600;{st}"><span>{c}</span><span style="font-size:24px;color:#AEB2BA;font-weight:500">{n}</span></div>'
    rows = ""
    for i, ch in enumerate(CHANNELS[:7]):
        f = i == 2
        txt = "#0A0B0E" if f else "#F5F5F7"
        sub = "#3B3F47" if f else "#C4C7CE"
        bar_bg = "rgba(10,11,14,.15)" if f else "rgba(255,255,255,.22)"
        bar = "#0A0B0E" if f else "#FFFFFF"
        style = ("background:#FFFFFF;transform:scale(1.035);box-shadow:0 22px 44px rgba(0,0,0,.5);z-index:3;position:relative" if f else "")
        rows += f"""<div style="height:104px;border-radius:18px;padding:0 24px;display:flex;align-items:center;gap:22px;{style}">
<div style="width:56px;font-size:24px;font-weight:600;color:{sub};font-variant-numeric:tabular-nums">{ch[0]}</div>
<div class="logo" style="width:96px;height:64px;background:{ch[2]};font-size:26px">{mono(ch[1])}</div>
<div style="flex:1;min-width:0;display:flex;flex-direction:column;gap:6px">
 <div style="display:flex;justify-content:space-between;align-items:baseline"><span style="font-size:28px;font-weight:600;color:{txt}">{ch[1]}</span><span style="font-size:24px;color:{sub};font-variant-numeric:tabular-nums">{ch[4]}</span></div>
 <div style="display:flex;align-items:center;gap:16px"><span style="font-size:24px;color:{sub};width:300px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">{ch[3]}</span><div style="flex:1;height:6px;border-radius:3px;background:{bar_bg}"><div style="width:{ch[5]}%;height:100%;border-radius:3px;background:{bar}"></div></div></div>
</div></div>"""
    ch = CHANNELS[2]
    return f"""
<div class="blur" style="{art(8)}"></div>
<div class="fill" style="background:rgba(10,11,14,.55)"></div>
{g_tabbar("Live")}
<div class="glassd" style="position:absolute;left:96px;top:166px;width:360px;height:860px;border-radius:28px;padding:20px;box-sizing:border-box;display:flex;flex-direction:column;gap:6px">
 <div class="meta" style="padding:8px 20px 12px;letter-spacing:.06em;text-transform:uppercase;font-size:22px">Categories</div>{cats}
</div>
<div style="position:absolute;left:488px;top:166px;width:820px;display:flex;flex-direction:column;gap:12px">{rows}</div>
<div class="glassd" style="position:absolute;left:1340px;top:166px;width:484px;height:860px;border-radius:28px;overflow:hidden;box-sizing:border-box">
 <div style="position:relative;height:272px;{art(8)}"><div class="live" style="position:absolute;left:20px;top:20px">LIVE</div>
 <div style="position:absolute;left:20px;bottom:16px;font-size:24px;font-weight:600;text-shadow:0 2px 8px rgba(0,0,0,.6)">Preview · muted</div></div>
 <div style="padding:28px 32px;display:flex;flex-direction:column;gap:14px">
  <div class="meta" style="text-transform:uppercase;letter-spacing:.08em;font-size:22px">Now · {ch[4]}</div>
  <div style="font-size:40px;font-weight:700;line-height:1.1">{ch[3]}</div>
  <div style="height:6px;border-radius:3px;background:rgba(255,255,255,.22)"><div style="width:58%;height:100%;border-radius:3px;background:#fff"></div></div>
  <p style="margin:0;font-size:26px;line-height:1.4;color:#D9DBE0">Highland Rovers host Port Ellis in the league decider, with full coverage from the touchline.</p>
  <div style="height:1px;background:rgba(255,255,255,.14);margin:10px 0"></div>
  <div class="meta" style="text-transform:uppercase;letter-spacing:.08em;font-size:22px">Next · {ch[7]}</div>
  <div style="font-size:30px;font-weight:600">{ch[6]}</div>
 </div>
</div>
{safe()}
{ring(112,306,328,72,16)}{ann(112,866,"◆ Initial focus: selected category (ringed)")}
{ann(488,990,"● Focused channel (103) · ↑↓ channels · ← categories · OK plays")}
"""

def g_detail():
    m = MOVIES[1]
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
<div class="fill" style="background:linear-gradient(90deg,rgba(10,11,14,.9) 0%,rgba(10,11,14,.55) 45%,rgba(10,11,14,0) 75%),linear-gradient(0deg,rgba(10,11,14,.8) 0%,transparent 40%)"></div>
<div style="position:absolute;left:96px;top:54px;display:flex;align-items:center;gap:14px;font-size:24px;color:#C4C7CE;font-weight:500">Movies <span style="opacity:.6">/</span> Adventure</div>
<div style="position:absolute;left:96px;top:190px;width:980px;display:flex;flex-direction:column;gap:20px">
  <h1 style="margin:0;font-size:112px;line-height:.98;font-weight:700;letter-spacing:-.025em">{m['t']}</h1>
  <div style="display:flex;gap:14px;align-items:center" class="meta">{m['y']} · {m['g']} · {m['r']} <span class="chip">{m['c']}</span><span class="chip">HD</span><span class="chip">5.1</span></div>
  <p style="margin:0;font-size:30px;line-height:1.4;color:#E8E9EC;width:900px">{m['s']} Shot on the North Sea coast over one winter, with a cast of local fishermen alongside the leads.</p>
  <div style="display:flex;gap:28px;margin-top:22px">
    <div class="btn f">{icon('play',26)}Resume · 1:12:40</div>
    <div class="btn g">Play from beginning</div>
  </div>
  <div style="width:520px;height:6px;border-radius:3px;background:rgba(255,255,255,.25);margin-top:6px"><div style="width:62%;height:100%;border-radius:3px;background:#fff"></div></div>
</div>
<div class="glassd" style="position:absolute;left:96px;bottom:54px;width:1728px;height:150px;border-radius:28px;display:flex;align-items:center;gap:72px;padding:0 44px;box-sizing:border-box">
  <div><div class="meta" style="font-size:22px;text-transform:uppercase;letter-spacing:.08em">Director</div><div style="font-size:28px;font-weight:600;margin-top:6px">Mara Ellison</div></div>
  <div><div class="meta" style="font-size:22px;text-transform:uppercase;letter-spacing:.08em">Cast</div><div style="font-size:28px;font-weight:600;margin-top:6px">Theo Hart, June Okafor, Ravi Lund, Ines Varga</div></div>
  <div><div class="meta" style="font-size:22px;text-transform:uppercase;letter-spacing:.08em">Audio</div><div style="font-size:28px;font-weight:600;margin-top:6px">English, French</div></div>
</div>
{safe()}
{ann(96,720,"◆ Initial focus: Resume (Play when there is no progress) · → Play from beginning · Back returns")}
"""

def g_player():
    m = MOVIES[1]
    btns = ""
    for ic, f in [("back", False), ("pause", True), ("fwd", False)]:
        st = "background:#fff;color:#0A0B0E;transform:scale(1.12);box-shadow:0 16px 36px rgba(0,0,0,.5)" if f else "background:rgba(255,255,255,.16);color:#fff;border:1px solid rgba(255,255,255,.2)"
        btns += f'<div style="width:80px;height:80px;border-radius:40px;display:flex;align-items:center;justify-content:center;{st}">{icon(ic, 36, 2.2)}</div>'
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
<div class="fill" style="background:linear-gradient(0deg,rgba(0,0,0,.78) 0%,rgba(0,0,0,.3) 30%,transparent 48%),linear-gradient(180deg,rgba(0,0,0,.5) 0%,transparent 18%)"></div>
<div style="position:absolute;left:96px;top:60px;display:flex;flex-direction:column;gap:6px"><div style="font-size:40px;font-weight:700">{m['t']}</div><div class="meta">{m['y']} · {m['r']}</div></div>
<div style="position:absolute;right:96px;top:66px;font-size:30px;font-weight:600;font-variant-numeric:tabular-nums">20:41</div>
<div class="glassd" style="position:absolute;left:96px;right:96px;bottom:54px;height:220px;border-radius:32px;padding:34px 44px;box-sizing:border-box;display:flex;flex-direction:column;gap:26px;background:rgba(22,24,30,.72)">
  <div style="display:flex;align-items:center;gap:24px;font-size:26px;font-variant-numeric:tabular-nums;font-weight:600">
    <span>1:12:40</span>
    <div style="flex:1;height:10px;border-radius:5px;background:rgba(255,255,255,.22);position:relative"><div style="width:62%;height:100%;border-radius:5px;background:#fff"></div><div style="position:absolute;left:62%;top:50%;width:26px;height:26px;margin:-13px 0 0 -13px;border-radius:13px;background:#fff;box-shadow:0 2px 10px rgba(0,0,0,.5)"></div></div>
    <span style="color:#C4C7CE">−41:20</span>
  </div>
  <div style="display:flex;align-items:center;justify-content:space-between">
    <div class="meta" style="width:360px">Ends at 21:22</div>
    <div style="display:flex;gap:28px;align-items:center">{btns}</div>
    <div style="width:360px;display:flex;justify-content:flex-end"><div class="btn g" style="height:64px">{icon('audio',28)}Audio · English 5.1</div></div>
  </div>
</div>
{ann(820,690,"◆ Initial focus: Play/Pause · ← → buttons · auto-hides after 5 s")}
{ann(96,180,"Overlay hidden: ← → seek 10 s · OK shows this · ☰ audio · Back hides, then exits")}
{safe()}
"""

def g_focus():
    def poster(f):
        cls = "card f" if f else "card"
        return (f'<div class="{cls}" style="width:240px;height:360px"><div class="fill" style="{art(4)}"></div><div class="ptitle">Glass Orchard</div>{'<div class="sheen"></div>' if f else ""}</div>')
    row_u = '<div style="width:640px;height:96px;border-radius:18px;padding:0 24px;display:flex;align-items:center;gap:20px;background:rgba(255,255,255,.06)"><div class="logo" style="width:84px;height:56px;background:#8A4FD6;font-size:24px">VC</div><span style="font-size:28px;font-weight:600">Velvet Cinema</span></div>'
    row_f = '<div style="width:640px;height:96px;border-radius:18px;padding:0 24px;display:flex;align-items:center;gap:20px;background:#fff;color:#0A0B0E;transform:scale(1.035);box-shadow:0 22px 44px rgba(0,0,0,.55)"><div class="logo" style="width:84px;height:56px;background:#8A4FD6;font-size:24px">VC</div><span style="font-size:28px;font-weight:600">Velvet Cinema</span></div>'
    ch = CHANNELS[3]
    return f"""
<div class="blur" style="{art(2)}"></div>
<div class="fill" style="background:rgba(10,11,14,.62)"></div>
<div style="position:absolute;left:96px;top:54px;font-size:44px;font-weight:700">Focus states</div>
<div style="position:absolute;left:96px;top:112px;font-size:24px;color:#C4C7CE">Unfocused → focused. Focus = white surface or lift + 1.10 scale + soft shadow + specular sheen.</div>
<div style="position:absolute;left:96px;top:196px;display:flex;gap:72px;align-items:flex-end">
  <div style="display:flex;flex-direction:column;gap:22px;align-items:center">{poster(False)}<div class="meta">Poster · rest</div></div>
  <div style="display:flex;flex-direction:column;gap:22px;align-items:center">{poster(True)}<div style="text-align:center"><div style="font-size:26px;font-weight:600">Glass Orchard</div><div class="meta">title appears on focus</div></div></div>
</div>
<div style="position:absolute;left:840px;top:196px;display:flex;flex-direction:column;gap:30px">
  <div style="display:flex;gap:48px;align-items:center"><div class="btn g">{icon('play',26)}Play</div><div class="btn f">{icon('play',26)}Play</div><span class="meta">Button</span></div>
  <div style="display:flex;gap:10px;align-items:center"><div class="tabs glass"><div class="tab">Live</div><div class="tab sel">Movies</div><div class="tab foc">Series</div></div><span class="meta" style="margin-left:36px">Tab: idle · selected · focused</span></div>
  {row_u}{row_f}<span class="meta">List row</span>
</div>
<div style="position:absolute;left:96px;top:700px;font-size:32px;font-weight:600">Live channel banner (player, on zap)</div>
<div class="glassd" style="position:absolute;left:96px;top:760px;width:1060px;height:170px;border-radius:28px;display:flex;align-items:center;gap:28px;padding:0 32px;box-sizing:border-box;background:rgba(22,24,30,.72)">
  <div style="font-size:48px;font-weight:700;font-variant-numeric:tabular-nums;width:110px">{ch[0]}</div>
  <div class="logo" style="width:120px;height:80px;background:{ch[2]};font-size:30px">{mono(ch[1])}</div>
  <div style="flex:1;display:flex;flex-direction:column;gap:8px">
   <div style="display:flex;gap:14px;align-items:center"><span style="font-size:32px;font-weight:700">{ch[1]}</span><span class="live">LIVE</span></div>
   <div style="font-size:26px">Now <b>{ch[3]}</b> <span style="color:#C4C7CE">· until 09:11 · then {ch[6]}</span></div>
   <div style="height:6px;border-radius:3px;background:rgba(255,255,255,.22)"><div style="width:81%;height:100%;border-radius:3px;background:#fff"></div></div>
  </div>
</div>
<div style="position:absolute;left:1260px;top:700px;width:564px">
  <div style="font-size:32px;font-weight:600;margin-bottom:20px">D-pad map · Home</div>
  {g_map()}
</div>
{safe()}
"""

def g_map(stroke="rgba(255,255,255,.5)", box="rgba(255,255,255,.12)", hi="#FFFFFF", hitext="#0A0B0E", r=14):
    def b(t, h=False):
        st = f"background:{hi};color:{hitext}" if h else f"background:{box};color:inherit"
        return f'<div style="height:44px;border-radius:{r}px;display:flex;align-items:center;justify-content:center;font-size:22px;font-weight:600;{st}">{t}</div>'
    arrow = f'<div style="text-align:center;font-size:20px;color:{stroke};line-height:20px">↕</div>'
    return (f'<div style="display:flex;flex-direction:column;gap:2px">{b("Tab bar  ← →", True)}{arrow}{b("Hero buttons  ← →")}{arrow}'
            f'{b("Continue watching  ← →")}{arrow}{b("Apps  ← →")}</div>')

def g_spec():
    sw = [("#0A0B0E", "Base"), ("#16181E", "Panel (opaque fallback)"), ("#FFFFFF1A", "Glass fill 10%"), ("#FFFFFF29", "Glass stroke 16%"),
          ("#F5F5F7", "Text"), ("#C4C7CE", "Text secondary"), ("#FFFFFF", "Focus surface"), ("#E5443A", "Live")]
    sws = "".join(f'<div><div class="sw" style="background:{h[:7]};opacity:{int(h[7:],16)/255 if len(h)>7 else 1}"></div><div style="font-size:20px;margin-top:8px;font-weight:600">{n}</div><div style="font-size:20px;color:#9EA3AD;font-family:monospace">{h}</div></div>' for h, n in sw)
    return f"""
<div class="fill" style="background:#111318"></div>
<div class="spec" style="position:absolute;left:96px;top:54px;right:96px;bottom:54px;display:grid;grid-template-columns:repeat(3,minmax(0,1fr));column-gap:64px">
 <div style="display:flex;flex-direction:column;gap:30px">
  <div><div style="font-size:56px;font-weight:700;letter-spacing:-.02em">1 · Glass</div><div style="font-size:26px;color:#C4C7CE;margin-top:6px">Closest to tvOS. Calm, neutral, content-tinted.</div></div>
  <div><h3>Rationale</h3><p>The artwork is the colour: every surface is a neutral tint over a blurred copy of whatever is focused, so the UI changes mood with the content and needs almost no chrome. Focus is the one loud thing on screen (a white surface or a lifted, shining card), which reads instantly from the sofa. It is the least risky direction to feel “premium”, and the most familiar to anyone who has used an Apple TV, without copying its assets or font.</p></div>
  <div><h3>Font · Inter (SIL OFL)</h3><p>Built for screens, large x-height that holds up at 3 m, true tabular figures for clocks, times and channel numbers, and a variable weight axis (one ~320 KB file in res/font). Neutral enough to sit behind any artwork.</p></div>
  <div><h3>Spacing</h3><p>8 px grid (4 dp). Safe margins 96 / 54 px. Row gap 40 px, card gap 40 px, panel padding 32 px.</p></div>
 </div>
 <div style="display:flex;flex-direction:column;gap:30px">
  <div><h3>Palette</h3><div style="display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:18px 16px">{sws}</div></div>
  <div><h3>Type scale · px @1080p / sp</h3><ul style="list-style:none;padding:0">
   <li><b>Display</b> 112 / 56 · Bold · −2.5%</li><li><b>Hero title</b> 96 / 48 · Bold</li><li><b>Headline</b> 40 / 20 · Bold</li><li><b>Row header</b> 32 / 16 · SemiBold</li><li><b>Body / tab</b> 28 / 14 · Regular–SemiBold</li><li><b>Meta (minimum)</b> 24 / 12 · Medium</li></ul></div>
  <div><h3>Corner radii</h3><p>Cards &amp; posters 16 px (8 dp) · list rows 18 px · panels 28–32 px · buttons, tabs, tab bar: full pill.</p></div>
 </div>
 <div style="display:flex;flex-direction:column;gap:30px">
  <div><h3>Focus</h3><p>Cards: scale 1.10, lift −12 px, shadow 0/36/64 @65% black, diagonal specular sheen. Buttons, tabs, rows: surface turns #FFFFFF with #0A0B0E text, scale 1.08 (rows 1.035). Title appears under a focused poster.</p></div>
  <div><h3>Motion</h3><p>Focus in 220 ms, cubic-bezier(0.2, 0.8, 0.2, 1) · focus out 160 ms ease-out · backdrop cross-fade 400 ms · row scroll 300 ms. On focus the poster art drifts 6 px toward the D-pad direction (fake parallax, a translate only).</p></div>
  <div><h3>Glass on a Fire TV Stick</h3><ul>
   <li>No live blur. RenderEffect needs API 31; Fire OS 7/8 is API 28/30.</li>
   <li>Blur the backdrop once: Coil transformation downscales to 1/8 (240×135), StackBlur r=12 off the main thread, cache by URL in memory and on disk. Draw it full-screen, scaled up: it is already blurry.</li>
   <li>“Glass” panels are then just a 10–55% tint + 1 px highlight stroke drawn over that bitmap: no per-panel blur.</li>
   <li>Player: video can't be blurred. Use a gradient scrim + 72% opaque panel (shown).</li>
   <li>Too heavy: per-card shadows on every item (draw only on the focused one, as a pre-rendered 9-patch) and blurring on every focus move (debounce 250 ms).</li></ul></div>
 </div>
</div>
"""

# ================================================================ DIRECTION 2: CINEMATIC
C_CSS = """
.tv{position:relative;width:1920px;height:1080px;overflow:hidden;background:#000;color:#F3EFE7;font-family:Inter,system-ui,sans-serif}
.fill{position:absolute;inset:0}
.serif{font-family:'Instrument Serif',Georgia,serif;font-weight:400}
.cap{font-size:22px;font-weight:600;letter-spacing:.16em;text-transform:uppercase}
.gold{color:#E9C46A}
.meta{font-size:24px;color:#B5AFA5;font-weight:500;font-variant-numeric:tabular-nums}
.tab{font-size:22px;font-weight:600;letter-spacing:.16em;text-transform:uppercase;color:#A8A29A;padding:10px 0;border-bottom:2px solid transparent}
.tab.sel{color:#F3EFE7;border-bottom-color:#E9C46A}
.btn{display:inline-flex;align-items:center;gap:14px;height:68px;padding:0 36px;border-radius:6px;font-size:26px;font-weight:600;white-space:nowrap;letter-spacing:.02em}
.btn.o{border:1.5px solid rgba(243,239,231,.55);color:#F3EFE7}
.btn.s{background:#F3EFE7;color:#0B0B0C}
.foc{box-shadow:0 0 0 3px #000,0 0 0 6px #E9C46A,0 0 48px 8px rgba(233,196,106,.38)}
.card{position:relative;border-radius:4px;overflow:hidden;flex:none}
.card.f{transform:scale(1.04);z-index:3}
.ptitle{position:absolute;left:18px;right:18px;bottom:16px;font-family:'Instrument Serif',Georgia,serif;font-size:34px;line-height:1;color:#fff;text-shadow:0 2px 14px rgba(0,0,0,.6)}
.prog{position:absolute;left:0;right:0;bottom:0;height:5px;background:rgba(255,255,255,.22)}
.prog i{display:block;height:100%;background:#E9C46A}
.live{font-size:20px;font-weight:700;letter-spacing:.16em;color:#FF6B6B}
.hair{height:1px;background:#2A2A2E}
.spec h3{font-size:20px;font-weight:600;letter-spacing:.16em;text-transform:uppercase;color:#E9C46A;margin:0 0 12px}
.spec p,.spec li{font-size:21px;line-height:1.45;color:#D8D2C8;margin:0}
.spec ul{margin:0;padding-left:22px;display:flex;flex-direction:column;gap:6px}
"""

def c_tabbar(sel="Home"):
    t = ""
    for n in ["Home", "Live", "Movies", "Series", "Search", "Settings"]:
        t += f'<div class="tab{" sel" if n == sel else ""}">{n}</div>'
    return (f'<div style="position:absolute;left:96px;right:96px;top:54px;height:64px;display:flex;align-items:center;gap:56px;z-index:10">'
            f'<div style="font-size:26px;font-weight:700;letter-spacing:.32em">JBOS</div><div style="width:1px;height:28px;background:#3A3A3E"></div>{t}'
            f'<div style="margin-left:auto;font-size:26px;font-weight:500;font-variant-numeric:tabular-nums;color:#D8D2C8">20:41</div></div>')

def c_home():
    m = MOVIES[0]
    cards = ""
    cw = [(MOVIES[1], 62, "48 min left"), (MOVIES[2], 25, "1 h 12 min left"), (MOVIES[5], 84, "22 min left"), (MOVIES[3], 40, "1 h 10 min left"), (MOVIES[6], 15, "1 h 24 min left")]
    for i, (mv, p, left) in enumerate(cw):
        f = i == 0
        cards += (f'<div style="display:flex;flex-direction:column;gap:14px;flex:none"><div class="card{" f foc" if f else ""}" style="width:360px;height:203px">'
                  f'<div class="fill" style="{art(mv["a"])}"></div><div class="prog"><i style="width:{p}%"></i></div></div>'
                  f'<div style="font-size:24px;font-weight:600;color:{"#F3EFE7" if f else "#B5AFA5"}">{mv["t"]} <span style="font-weight:500;color:#8E887F">· {left}</span></div></div>')
    apps = "".join(f'<div style="display:flex;align-items:center;gap:12px;height:60px;padding:0 24px;border:1.5px solid #3A3A3E;border-radius:6px;font-size:24px;font-weight:600;color:#D8D2C8">{icon(ic,28,1.8)}{n}</div>' for n, ic, _ in APPS)
    return f"""
<div class="fill" style="{art(m['a'])};left:560px"></div>
<div class="fill" style="background:linear-gradient(90deg,#000 0%,#000 26%,rgba(0,0,0,.55) 48%,rgba(0,0,0,0) 72%),linear-gradient(0deg,#000 0%,#000 36%,rgba(0,0,0,0) 62%),linear-gradient(180deg,rgba(0,0,0,.7) 0%,transparent 16%)"></div>
{c_tabbar("Home")}
<div style="position:absolute;left:96px;top:180px;width:1000px;display:flex;flex-direction:column;gap:18px">
  <div class="cap gold">Tonight's feature</div>
  <h1 class="serif" style="margin:0;font-size:150px;line-height:.92;letter-spacing:-.01em">{m['t']}</h1>
  <div class="serif" style="font-size:38px;font-style:italic;color:#D8D2C8;line-height:1.2;width:860px">One crossing. One night. Everything they left on the far shore.</div>
  <div class="meta" style="margin-top:4px">{m['y']}   ·   {m['g']}   ·   {m['r']}   ·   {m['c']}</div>
  <div style="display:flex;gap:24px;margin-top:16px"><div class="btn s">{icon('play',24)}Play</div><div class="btn o">Details</div></div>
</div>
<div class="cap" style="position:absolute;left:96px;top:640px;color:#A8A29A">Continue watching</div>
<div style="position:absolute;left:96px;top:690px;display:flex;gap:32px">{cards}</div>
<div style="position:absolute;left:96px;top:956px;display:flex;align-items:center;gap:20px"><span class="cap" style="color:#A8A29A;margin-right:12px">Apps</span>{apps}</div>
{safe()}
{ring(302,58,102,58,4)}{ann(302,126,"◆ Initial focus: selected tab")}
{ann(480,640,"● Shown focused · ← → within row · ↑ hero · ↓ apps strip")}
"""

def c_live():
    chs = CHANNELS[:5]
    times = ["08:30", "09:00", "09:30", "10:00"]
    grid_x0, px_per_min = 420, 1404 / 120  # 08:30–10:30 across 1404px
    def block(start, end, title, focus=False, now_ch=False):
        def mins(t):
            h, m = t.split(":"); return (int(h) - 8) * 60 + int(m) - 30
        s, e = max(mins(start), 0), min(mins(end), 120)
        x, w = s * px_per_min, (e - s) * px_per_min - 6
        st = ("background:#1C1912;box-shadow:0 0 0 3px #000,0 0 0 6px #E9C46A,0 0 40px 6px rgba(233,196,106,.32);z-index:3;color:#F3EFE7"
              if focus else "background:#141416;color:#D8D2C8")
        return (f'<div style="position:absolute;left:{x:.0f}px;top:6px;width:{w:.0f}px;height:72px;border-radius:4px;{st};padding:0 18px;box-sizing:border-box;display:flex;flex-direction:column;justify-content:center;overflow:hidden">'
                f'<div style="font-size:24px;font-weight:600;white-space:nowrap;overflow:hidden;text-overflow:ellipsis">{title}</div>'
                f'<div style="font-size:20px;color:#8E887F;white-space:nowrap">{start} – {end}</div></div>')
    sched = {
        101: [("08:00", "09:00", "Morning Briefing"), ("09:00", "09:30", "World Desk"), ("09:30", "10:30", "Markets Today")],
        102: [("08:30", "09:15", "Coastal Kitchens"), ("09:15", "10:00", "Tide Tables"), ("10:00", "10:30", "Harbour Lights")],
        103: [("07:45", "09:45", "Match Day Live"), ("09:45", "10:30", "Post-match")],
        104: [("07:20", "09:11", "Glass Orchard"), ("09:11", "10:58", "Paper Lanterns")],
        105: [("08:15", "09:10", "Rivers of Ice"), ("09:10", "10:05", "Night Birds"), ("10:05", "10:30", "Short Films")],
    }
    rows = ""
    for i, ch in enumerate(chs):
        fr = ch[0] == 104
        blocks = "".join(block(a, b, t, focus=(fr and t == "Glass Orchard")) for a, b, t in sched[ch[0]])
        rows += (f'<div style="position:relative;height:84px;display:flex">'
                 f'<div style="width:{grid_x0-96}px;display:flex;align-items:center;gap:18px;flex:none"><span class="serif" style="font-size:40px;color:{"#E9C46A" if fr else "#8E887F"};width:76px">{ch[0]}</span>'
                 f'<span style="font-size:26px;font-weight:600;color:{"#F3EFE7" if fr else "#B5AFA5"}">{ch[1]}</span></div>'
                 f'<div style="position:relative;flex:1">{blocks}</div></div>')
    now_x = grid_x0 + 11 * px_per_min  # now = 08:41
    th = "".join(f'<div class="meta" style="position:absolute;left:{grid_x0 - 96 + i*30*px_per_min:.0f}px;top:0">{t}</div>' for i, t in enumerate(times))
    ch = CHANNELS[3]
    cats = "".join(f'<div class="tab{" sel" if c=="Movies" else ""}" style="font-size:22px">{c}</div>' for c in ["All", "News", "Sports", "Movies", "Kids", "Documentary", "Music", "Regional"])
    return f"""
<div class="fill" style="{art(4)};left:900px;height:560px"></div>
<div class="fill" style="background:linear-gradient(90deg,#000 0%,#000 47%,rgba(0,0,0,.4) 66%,rgba(0,0,0,.1) 100%),linear-gradient(0deg,#000 0%,#000 48%,rgba(0,0,0,0) 62%)"></div>
{c_tabbar("Live")}
<div style="position:absolute;left:96px;top:160px;width:900px;display:flex;flex-direction:column;gap:12px">
  <div class="cap"><span class="gold">{ch[0]} · {ch[1]}</span>   <span class="live">● LIVE</span></div>
  <h1 class="serif" style="margin:0;font-size:100px;line-height:1">{ch[3]}</h1>
  <div class="meta">{ch[4]}  ·  Film  ·  Mystery  ·  28 min left</div>
  <p style="margin:0;font-size:28px;line-height:1.4;color:#D8D2C8;width:820px">In a valley of greenhouses, a botanist finds the one tree that should not have survived the frost.</p>
</div>
<div style="position:absolute;left:96px;top:470px;display:flex;gap:44px">{cats}</div>
<div style="position:absolute;left:96px;right:96px;top:552px;height:30px">{th}</div>
<div style="position:absolute;left:96px;right:96px;top:596px" class="hair"></div>
<div style="position:absolute;left:96px;right:96px;top:604px;display:flex;flex-direction:column">{rows}</div>
<div style="position:absolute;left:{now_x:.0f}px;top:588px;width:2px;height:438px;background:#E9C46A;z-index:4"></div>
<div style="position:absolute;left:{now_x-30:.0f}px;top:552px;background:#E9C46A;color:#000;font-size:20px;font-weight:700;padding:2px 8px;border-radius:3px;z-index:4">08:41</div>
{safe()}
{ann(1180,404,"◆ Initial focus: what's on now, on the last channel watched")}
{ann(820,1034,"● ↑↓ channel · ← → earlier/later · OK on now = play · ↑ from first row = categories")}
"""

def c_detail():
    m = MOVIES[1]
    return f"""
<div class="fill" style="{art(m['a'])};left:700px"></div>
<div class="fill" style="background:linear-gradient(90deg,#000 0%,#000 36%,rgba(0,0,0,.5) 56%,rgba(0,0,0,0) 80%),linear-gradient(0deg,#000 0%,rgba(0,0,0,0) 34%)"></div>
<div class="cap" style="position:absolute;left:96px;top:60px;color:#8E887F">Movies  /  Adventure</div>
<div style="position:absolute;left:96px;top:150px;width:1000px;display:flex;flex-direction:column;gap:20px">
  <div class="cap gold">Adventure · {m['y']}</div>
  <h1 class="serif" style="margin:0;font-size:156px;line-height:.9">Saltwater<br>Kings</h1>
  <div class="serif" style="font-size:38px;font-style:italic;color:#D8D2C8">Three brothers. One boat. No more seasons.</div>
  <div class="meta">{m['r']}   ·   {m['c']}   ·   HD   ·   5.1   ·   English, French</div>
  <p style="margin:0;font-size:28px;line-height:1.45;color:#D8D2C8;width:860px">{m['s']} Shot on the North Sea coast over one winter.</p>
  <div style="display:flex;gap:24px;margin-top:18px;align-items:center">
    <div class="btn s foc" style="transform:scale(1.04)">{icon('play',24)}Resume  1:12:40</div>
    <div class="btn o">From the beginning</div>
  </div>
</div>
<div style="position:absolute;left:96px;bottom:54px;width:1100px;display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:28px">
  <div><div class="cap" style="color:#8E887F">Director</div><div style="font-size:28px;margin-top:8px">Mara Ellison</div></div>
  <div><div class="cap" style="color:#8E887F">Starring</div><div style="font-size:28px;margin-top:8px">Theo Hart, June Okafor, Ravi Lund</div></div>
</div>
{safe()}
{ann(820,804,"◆ Initial focus: Resume (Play if new) · → From the beginning")}
"""

def c_player():
    m = MOVIES[1]
    def b(ic, f=False):
        st = "background:#F3EFE7;color:#0B0B0C;box-shadow:0 0 0 3px #000,0 0 0 6px #E9C46A,0 0 40px 8px rgba(233,196,106,.35)" if f else "border:1.5px solid rgba(243,239,231,.45);color:#F3EFE7"
        return f'<div style="width:76px;height:76px;border-radius:38px;display:flex;align-items:center;justify-content:center;{st}">{icon(ic,32,2)}</div>'
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
<div class="fill" style="background:linear-gradient(0deg,rgba(0,0,0,.92) 0%,rgba(0,0,0,.55) 26%,transparent 46%)"></div>
<div style="position:absolute;left:96px;right:96px;bottom:54px;display:flex;flex-direction:column;gap:26px">
  <div style="display:flex;align-items:flex-end;justify-content:space-between">
    <div><div class="cap gold">Now playing</div><div class="serif" style="font-size:72px;line-height:1;margin-top:8px">{m['t']}</div></div>
    <div style="display:flex;gap:22px;align-items:center">{b('back')}{b('pause',True)}{b('fwd')}<div style="width:24px"></div><div class="btn o" style="height:60px;font-size:24px">{icon('audio',26)}English 5.1</div></div>
  </div>
  <div style="position:relative;height:4px;background:rgba(243,239,231,.25)"><div style="width:62%;height:100%;background:#E9C46A"></div><div style="position:absolute;left:62%;top:-8px;width:3px;height:20px;background:#F3EFE7"></div></div>
  <div style="display:flex;justify-content:space-between" class="meta"><span style="color:#F3EFE7">1:12:40</span><span>Ends 21:22</span><span>−41:20</span></div>
</div>
{ann(1040,700,"◆ Initial focus: Play/Pause · ← → buttons · auto-hides after 5 s")}
{safe()}
"""

def c_focus():
    def poster(f):
        return (f'<div class="card{" f foc" if f else ""}" style="width:240px;height:360px"><div class="fill" style="{art(6)}"></div><div class="ptitle">Northbound</div></div>')
    ch = CHANNELS[1]
    return f"""
<div class="fill" style="background:#000"></div>
<div class="serif" style="position:absolute;left:96px;top:54px;font-size:72px">Focus states</div>
<div style="position:absolute;left:96px;top:140px;font-size:24px;color:#B5AFA5">Unfocused → focused. Focus = a gold ring with a black gap and a warm glow; scale stays small (1.04).</div>
<div style="position:absolute;left:96px;top:220px;display:flex;gap:64px;align-items:flex-end">
  <div style="display:flex;flex-direction:column;gap:20px">{poster(False)}<div class="meta">Poster · rest</div></div>
  <div style="display:flex;flex-direction:column;gap:20px">{poster(True)}<div class="meta" style="color:#F3EFE7">Poster · focused</div></div>
</div>
<div style="position:absolute;left:820px;top:220px;display:flex;flex-direction:column;gap:40px">
  <div style="display:flex;gap:40px;align-items:center"><div class="btn o">Details</div><div class="btn s foc">Details</div><span class="meta">Button</span></div>
  <div style="display:flex;gap:44px;align-items:center"><div class="tab">Live</div><div class="tab sel">Movies</div><div class="tab" style="color:#000;background:#F3EFE7;padding:10px 18px;border-radius:4px;box-shadow:0 0 0 3px #000,0 0 0 6px #E9C46A">Series</div><span class="meta">Tab: idle · selected · focused</span></div>
  <div style="display:flex;gap:40px;align-items:center">
    <div style="width:300px;height:76px;background:#141416;border-radius:4px;padding:0 18px;display:flex;flex-direction:column;justify-content:center"><div style="font-size:24px;font-weight:600;color:#D8D2C8">Tide Tables</div><div style="font-size:20px;color:#8E887F">09:15 – 10:00</div></div>
    <div class="foc" style="width:300px;height:76px;background:#1C1912;border-radius:4px;padding:0 18px;display:flex;flex-direction:column;justify-content:center"><div style="font-size:24px;font-weight:600">Tide Tables</div><div style="font-size:20px;color:#8E887F">09:15 – 10:00</div></div>
    <span class="meta">Guide cell</span></div>
</div>
<div class="cap" style="position:absolute;left:96px;top:700px;color:#A8A29A">Live channel banner (player, on zap)</div>
<div style="position:absolute;left:96px;top:750px;width:1100px;height:210px;background:linear-gradient(90deg,rgba(0,0,0,.92),rgba(0,0,0,.6));border-left:0;display:flex;align-items:center;gap:36px">
  <div class="serif gold" style="font-size:120px;line-height:1;width:200px">{ch[0]}</div>
  <div style="display:flex;flex-direction:column;gap:10px">
    <div class="cap"><span style="color:#F3EFE7">{ch[1]}</span>   <span class="live">● LIVE</span></div>
    <div class="serif" style="font-size:56px;line-height:1">{ch[3]}</div>
    <div class="meta">Now, until 09:15   ·   Next  <span style="color:#F3EFE7">{ch[6]}</span></div>
  </div>
</div>
<div style="position:absolute;left:1280px;top:700px;width:544px">
  <div class="cap" style="color:#A8A29A;margin-bottom:20px">D-pad map · Home</div>
  {g_map(stroke="#8E887F", box="#141416", hi="#F3EFE7", hitext="#000", r=4)}
</div>
{safe()}
"""

def c_spec():
    sw = [("#000000", "Black"), ("#0E0E10", "Surface"), ("#1C1912", "Focus fill"), ("#2A2A2E", "Hairline"),
          ("#F3EFE7", "Warm white"), ("#B5AFA5", "Secondary"), ("#E9C46A", "Gold · focus"), ("#FF6B6B", "Live")]
    sws = "".join(f'<div><div style="height:84px;border-radius:4px;border:1px solid #2A2A2E;background:{h}"></div><div style="font-size:20px;margin-top:8px;font-weight:600">{n}</div><div style="font-size:20px;color:#8E887F;font-family:monospace">{h}</div></div>' for h, n in sw)
    return f"""
<div class="fill" style="background:#0B0B0C"></div>
<div class="spec" style="position:absolute;left:96px;top:54px;right:96px;bottom:54px;display:grid;grid-template-columns:repeat(3,minmax(0,1fr));column-gap:64px">
 <div style="display:flex;flex-direction:column;gap:30px">
  <div><div class="serif" style="font-size:80px;line-height:1">2 · Cinematic</div><div style="font-size:26px;color:#B5AFA5;margin-top:10px">Editorial, full-bleed, deep black.</div></div>
  <div><h3>Rationale</h3><p>Treat every screen like a film title card: one big image, one serif headline, a quiet column of facts, and black everywhere else. Black is also the cheapest pixel on an OLED and the most forgiving on a dim TV. Focus is shown with a gold ring and glow instead of big jumps in size, so grids and the TV guide stay stable and easy to scan: nothing grows into its neighbour. It is the most distinctive look for a movie-heavy library, and it turns Live TV into a proper programme guide.</p></div>
  <div><h3>Fonts · Instrument Serif + Inter (both SIL OFL)</h3><p>Instrument Serif is a condensed display serif with real character at 72 px and above; it is never used under 34 px. Inter does all UI, numbers and metadata (tabular figures, readable at 24 px). Two small files, ~60 KB + ~320 KB.</p></div>
 </div>
 <div style="display:flex;flex-direction:column;gap:30px">
  <div><h3>Palette</h3><div style="display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:18px 16px">{sws}</div></div>
  <div><h3>Type scale · px @1080p / sp</h3><ul style="list-style:none;padding:0">
   <li><b>Display (serif)</b> 150 / 75</li><li><b>Headline (serif)</b> 100 / 50 · 72 / 36</li><li><b>Logline (serif italic)</b> 38 / 19</li><li><b>Body</b> 28 / 14 · Inter Regular</li><li><b>Label caps</b> 22 / 11 · Inter SemiBold · +16% tracking</li><li><b>Meta (minimum)</b> 24 / 12 · tabular</li></ul></div>
  <div><h3>Radii &amp; grid</h3><p>Radii 4 px (2 dp) cards and cells, 6 px buttons, 0 for panels. 12-column grid inside 96 / 54 px safe margins, 32 px gutters, 8 px baseline.</p></div>
 </div>
 <div style="display:flex;flex-direction:column;gap:30px">
  <div><h3>Focus</h3><p>3 px black gap + 3 px gold #E9C46A ring + 48 px gold glow at 38%. Cards scale 1.04, no lift. Guide cells don't scale at all, only ring + warm fill. Unfocused labels drop to secondary grey; the focused label turns warm white.</p></div>
  <div><h3>Motion</h3><p>Ring and glow fade in 160 ms, ease-out · scale 200 ms, cubic-bezier(0.4, 0, 0.2, 1) · hero and guide header art cross-fade 600 ms ease-in-out after 300 ms of rest (no flashing while scrolling) · guide scroll 250 ms.</p></div>
  <div><h3>Performance</h3><ul>
   <li>No blur at all. Only gradients and solid black.</li>
   <li>Glow: one pre-rendered radial bitmap drawn behind the focused item only (drawBehind), never a live shadow on every item.</li>
   <li>Full-bleed art: decode at 1280×720 RGB_565 and cache; cross-fade two layers, keep at most three in memory.</li>
   <li>Guide: a lazy 2-D grid. Load EPG for visible channels only (XMLTV parser exists in core:xtream).</li>
   <li>Risk: Instrument Serif has a single weight, so the hierarchy rests on size and caps.</li></ul></div>
 </div>
</div>
"""

# ================================================================ DIRECTION 3: JBOS IDENTITY ("Ember")
J_CSS = """
.tv{position:relative;width:1920px;height:1080px;overflow:hidden;background:#0E1016;color:#F4F2EE;font-family:Inter,system-ui,sans-serif}
.fill{position:absolute;inset:0}
.sora{font-family:Sora,Inter,sans-serif}
.meta{font-size:24px;color:#A9AEBD;font-weight:500;font-variant-numeric:tabular-nums}
.surf{background:#171A24}
.raised{background:#222636}
.btn{display:inline-flex;align-items:center;gap:14px;height:72px;padding:0 36px;border-radius:20px;font-size:28px;font-weight:600;white-space:nowrap;font-family:Sora,Inter,sans-serif}
.btn.e{background:#FF6B3D;color:#1A0B05}
.btn.r{background:#222636;color:#F4F2EE}
.efoc{box-shadow:0 0 0 4px #0E1016,0 0 0 8px #FF6B3D,0 24px 48px rgba(255,107,61,.28);transform:translateY(-6px) scale(1.07);z-index:3;position:relative}
.card{position:relative;border-radius:24px;overflow:hidden;flex:none}
.ptitle{position:absolute;left:20px;right:20px;bottom:18px;font-family:Sora,Inter,sans-serif;font-weight:700;font-size:26px;line-height:1.05;color:#fff;text-shadow:0 2px 12px rgba(0,0,0,.5)}
.prog{height:8px;border-radius:4px;background:#2C3142}
.prog i{display:block;height:100%;border-radius:4px;background:#FF6B3D}
.pill{display:inline-flex;align-items:center;gap:8px;height:36px;padding:0 14px;border-radius:18px;font-size:22px;font-weight:700}
.live{background:#FF6B3D;color:#1A0B05}
.logo{display:flex;align-items:center;justify-content:center;font-weight:700;color:#fff;border-radius:14px;flex:none;font-family:Sora,Inter,sans-serif}
.spec h3{font-size:22px;font-weight:700;letter-spacing:.04em;color:#FF8A62;margin:0 0 12px;font-family:Sora,Inter,sans-serif}
.spec p,.spec li{font-size:21px;line-height:1.45;color:#D6D8E0;margin:0}
.spec ul{margin:0;padding-left:22px;display:flex;flex-direction:column;gap:6px}
"""

def j_mark(size=48):
    return (f'<svg aria-hidden="true" width="{size}" height="{size}" viewBox="0 0 48 48" style="flex:none"><rect width="48" height="48" rx="15" fill="#FF6B3D"/>'
            f'<path d="M19 13v15.5a6.5 6.5 0 0 1-6.5 6.5" fill="none" stroke="#1A0B05" stroke-width="5" stroke-linecap="round"/>'
            f'<circle cx="30.5" cy="27.5" r="6.5" fill="none" stroke="#1A0B05" stroke-width="5"/><path d="M24 13v14" stroke="#1A0B05" stroke-width="5" stroke-linecap="round"/></svg>')

def j_tabbar(sel="Home"):
    t = ""
    for n in ["Home", "Live", "Movies", "Series"]:
        if n == sel:
            t += f'<div style="position:relative;height:56px;padding:0 28px;border-radius:16px;background:#222636;display:flex;align-items:center;font-size:27px;font-weight:600;color:#F4F2EE">{n}<i style="position:absolute;left:50%;bottom:6px;width:20px;height:5px;margin-left:-10px;border-radius:3px;background:#FF6B3D"></i></div>'
        else:
            t += f'<div style="height:56px;padding:0 28px;display:flex;align-items:center;font-size:27px;font-weight:600;color:#A9AEBD">{n}</div>'
    for ic in ["search", "settings"]:
        t += f'<div aria-label="{ic}" style="height:56px;padding:0 18px;display:flex;align-items:center;color:#A9AEBD">{icon(ic,30,2.2)}</div>'
    return (f'<div style="position:absolute;left:96px;right:96px;top:54px;height:72px;display:flex;align-items:center;gap:40px;z-index:10">'
            f'<div style="display:flex;align-items:center;gap:14px">{j_mark(48)}<span class="sora" style="font-size:32px;font-weight:700;letter-spacing:-.01em">jbos</span></div>'
            f'<div class="surf" style="display:flex;align-items:center;padding:8px;border-radius:22px;gap:2px">{t}</div>'
            f'<div style="margin-left:auto;display:flex;align-items:center;gap:20px"><span class="meta">Sat 20 Dec</span><span class="sora" style="font-size:30px;font-weight:600">20:41</span></div></div>')

def j_home():
    m = MOVIES[0]
    onnow = ""
    for ch in [CHANNELS[2], CHANNELS[0], CHANNELS[3]]:
        onnow += (f'<div class="surf" style="height:98px;border-radius:20px;display:flex;align-items:center;gap:18px;padding:0 20px">'
                  f'<div class="logo" style="width:84px;height:58px;background:{ch[2]};font-size:24px">{mono(ch[1])}</div>'
                  f'<div style="flex:1;min-width:0;display:flex;flex-direction:column;gap:8px"><div style="display:flex;justify-content:space-between"><span style="font-size:26px;font-weight:600">{ch[3]}</span><span class="meta">{ch[0]}</span></div>'
                  f'<div class="prog" style="height:6px"><i style="width:{ch[5]}%"></i></div></div></div>')
    cw = [(MOVIES[1], 62, "48 min left"), (MOVIES[2], 25, "1 h 12 min left"), (MOVIES[5], 84, "22 min left"), (MOVIES[3], 40, "1 h 10 min left"), (MOVIES[6], 15, "1 h 24 min")]
    cards = ""
    for i, (mv, p, left) in enumerate(cw):
        f = i == 0
        cards += (f'<div style="display:flex;flex-direction:column;gap:12px;flex:none;width:384px">'
                  f'<div class="card{" efoc" if f else ""}" style="width:384px;height:216px"><div class="fill" style="{art(mv["a"])}"></div></div>'
                  f'<div class="prog" style="height:6px;margin-top:{"10px" if f else "0"}"><i style="width:{p}%"></i></div>'
                  f'<div style="display:flex;justify-content:space-between;font-size:24px"><span style="font-weight:600;color:{"#F4F2EE" if f else "#C9CCD6"}">{mv["t"]}</span><span class="meta">{left}</span></div></div>')
    apps = "".join(f'<div class="raised" style="height:84px;border-radius:22px;display:flex;align-items:center;gap:14px;padding:0 26px 0 18px;font-size:26px;font-weight:600;flex:none"><div style="width:52px;height:52px;border-radius:16px;background:{c};display:flex;align-items:center;justify-content:center">{icon(ic,30,2.2,"#fff")}</div>{n}</div>' for n, ic, c in APPS)
    return f"""
{j_tabbar("Home")}
<div class="card" style="position:absolute;left:96px;top:158px;width:1180px;height:360px;border-radius:36px">
  <div class="fill" style="{art(m['a'])}"></div>
  <div class="fill" style="background:linear-gradient(90deg,rgba(14,16,22,.92) 0%,rgba(14,16,22,.55) 50%,rgba(14,16,22,0) 80%)"></div>
  <div style="position:absolute;left:52px;top:44px;width:760px;display:flex;flex-direction:column;gap:14px">
    <div style="display:flex;gap:12px"><span class="pill" style="background:rgba(255,107,61,.18);color:#FF8A62">Spotlight</span><span class="pill" style="background:rgba(255,255,255,.12);color:#F4F2EE">New this week</span></div>
    <h1 class="sora" style="margin:0;font-size:76px;line-height:1;font-weight:700;letter-spacing:-.02em">{m['t']}</h1>
    <div class="meta" style="color:#D6D8E0">{m['y']} · {m['g']} · {m['r']} · {m['c']}</div>
    <div style="display:flex;gap:20px;margin-top:12px"><div class="btn e">{icon('play',26)}Play</div><div class="btn r" style="background:rgba(34,38,54,.85)">Details</div></div>
  </div>
</div>
<div style="position:absolute;left:1308px;top:158px;width:516px;display:flex;flex-direction:column;gap:12px">
  <div style="display:flex;justify-content:space-between;align-items:baseline;height:30px"><span class="sora" style="font-size:28px;font-weight:600">On now</span><span class="meta">from your last category</span></div>
  {onnow}
</div>
<div class="sora" style="position:absolute;left:96px;top:556px;font-size:32px;font-weight:600">Continue watching</div>
<div style="position:absolute;left:96px;top:612px;display:flex;gap:40px">{cards}</div>
<div style="position:absolute;left:96px;top:924px;display:flex;gap:24px">{apps}</div>
{safe()}
{ring(274,58,142,68,18)}{ann(274,134,"◆ Initial focus: selected tab")}
{ann(520,560,"● Shown focused · ← → within row · ↑ Spotlight · ↓ apps · OK resumes")}
"""

def j_live():
    cats = ""
    for i, (c, n) in enumerate(CATS):
        s = i == 1
        st = "background:#222636;color:#F4F2EE" if s else "color:#A9AEBD"
        dot = '<i style="width:8px;height:28px;border-radius:4px;background:#FF6B3D;flex:none"></i>' if s else '<i style="width:8px;flex:none"></i>'
        cats += f'<div style="height:64px;border-radius:18px;display:flex;align-items:center;gap:14px;padding:0 18px 0 12px;font-size:27px;font-weight:600;{st}">{dot}<span style="flex:1">{c}</span><span class="meta" style="font-size:22px">{n}</span></div>'
    rows = ""
    for i, ch in enumerate(CHANNELS[:7]):
        f = i == 2
        st = "background:#222636" + (";box-shadow:0 0 0 4px #0E1016,0 0 0 8px #FF6B3D,0 20px 44px rgba(255,107,61,.22);transform:scale(1.03);position:relative;z-index:3" if f else "")
        rows += (f'<div style="height:102px;border-radius:22px;display:flex;align-items:center;gap:22px;padding:0 24px;{st if f else ""}">'
                 f'<div class="sora" style="width:84px;font-size:36px;font-weight:700;color:{"#FF6B3D" if f else "#5D6378"}">{ch[0]}</div>'
                 f'<div class="logo" style="width:92px;height:62px;background:{ch[2]};font-size:24px">{mono(ch[1])}</div>'
                 f'<div style="flex:1;min-width:0;display:flex;flex-direction:column;gap:6px"><div style="font-size:28px;font-weight:600;color:{"#F4F2EE" if f else "#D6D8E0"}">{ch[1]}</div>'
                 f'<div class="meta" style="white-space:nowrap">{ch[3]} · {ch[4]}</div></div>'
                 f'<div style="width:110px" class="prog"><i style="width:{ch[5]}%"></i></div></div>')
    ch = CHANNELS[2]
    return f"""
{j_tabbar("Live")}
<div style="position:absolute;left:96px;top:166px;width:340px;display:flex;flex-direction:column;gap:6px">{cats}</div>
<div style="position:absolute;left:468px;top:166px;width:830px;display:flex;flex-direction:column;gap:12px">{rows}</div>
<div class="surf" style="position:absolute;left:1332px;top:166px;width:492px;height:860px;border-radius:36px;overflow:hidden">
  <div style="position:relative;height:276px;{art(8)}"><span class="pill live" style="position:absolute;left:22px;top:22px">● LIVE</span></div>
  <div style="padding:28px 32px;display:flex;flex-direction:column;gap:16px">
    <div style="display:flex;gap:14px;align-items:center"><div class="logo" style="width:72px;height:48px;background:{ch[2]};font-size:20px">{mono(ch[1])}</div><span style="font-size:26px;font-weight:600">{ch[0]} · {ch[1]}</span></div>
    <div class="sora" style="font-size:42px;font-weight:700;line-height:1.1">{ch[3]}</div>
    <div style="display:flex;align-items:center;gap:16px"><div class="prog" style="flex:1"><i style="width:58%"></i></div><span class="meta">50 min left</span></div>
    <p style="margin:0;font-size:26px;line-height:1.4;color:#D6D8E0">Highland Rovers host Port Ellis in the league decider.</p>
    <div class="raised" style="border-radius:20px;padding:18px 22px;display:flex;justify-content:space-between;align-items:center;margin-top:8px"><div><div class="meta" style="font-size:22px">Up next · {ch[7]}</div><div style="font-size:28px;font-weight:600;margin-top:4px">{ch[6]}</div></div></div>
    <div class="meta" style="font-size:22px;margin-top:4px">In the player, ▲ ▼ changes channel</div>
  </div>
</div>
{safe()}
{ring(96,236,340,70,18)}{ann(96,744,"◆ Initial focus: News (ringed)")}
{ann(468,990,"● Focused channel (103) · ↑↓ channels · ← categories · OK plays")}
"""

def j_detail():
    m = MOVIES[1]
    return f"""
<div style="position:absolute;right:-200px;top:-260px;width:1300px;height:1000px;border-radius:50%;{art(m['a'])};filter:blur(90px);opacity:.45"></div>
<div style="position:absolute;left:96px;top:54px;display:flex;align-items:center;gap:14px">{j_mark(40)}<span class="meta">Movies  ›  Adventure</span></div>
<div class="card" style="position:absolute;left:96px;top:168px;width:460px;height:690px;border-radius:32px;box-shadow:0 30px 80px rgba(0,0,0,.5)"><div class="fill" style="{art(m['a'])}"></div><div class="ptitle" style="font-size:44px;bottom:32px;left:32px">Saltwater Kings</div></div>
<div style="position:absolute;left:640px;top:180px;width:1100px;display:flex;flex-direction:column;gap:22px">
  <div style="display:flex;gap:12px"><span class="pill" style="background:#222636">Adventure</span><span class="pill" style="background:#222636">{m['y']}</span><span class="pill" style="background:#222636">{m['r']}</span><span class="pill" style="background:#222636">{m['c']}</span><span class="pill" style="background:#222636">HD · 5.1</span></div>
  <h1 class="sora" style="margin:0;font-size:96px;line-height:1;font-weight:700;letter-spacing:-.025em">{m['t']}</h1>
  <p style="margin:0;font-size:30px;line-height:1.45;color:#D6D8E0;width:1000px">{m['s']} Shot on the North Sea coast over one winter, with a cast of local fishermen alongside the leads.</p>
  <div style="display:flex;gap:28px;align-items:center;margin-top:24px">
    <div class="btn e efoc">{icon('play',26)}Resume · 1:12:40</div>
    <div class="btn r">From the start</div>
  </div>
  <div style="display:flex;align-items:center;gap:16px;width:560px;margin-top:4px"><div class="prog" style="flex:1"><i style="width:62%"></i></div><span class="meta">48 min left</span></div>
  <div style="display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:24px;margin-top:40px;width:1000px">
    <div class="surf" style="border-radius:24px;padding:22px 28px"><div class="meta" style="font-size:22px">Director</div><div style="font-size:28px;font-weight:600;margin-top:6px">Mara Ellison</div></div>
    <div class="surf" style="border-radius:24px;padding:22px 28px"><div class="meta" style="font-size:22px">Cast</div><div style="font-size:28px;font-weight:600;margin-top:6px">Theo Hart, June Okafor, Ravi Lund</div></div>
  </div>
</div>
{safe()}
{ann(1240,612,"◆ Initial focus: Resume (Play if new) · → From the start")}
"""

def j_player():
    m = MOVIES[1]
    def b(ic, f=False, size=80):
        st = "background:#FF6B3D;color:#1A0B05;box-shadow:0 0 0 4px #171A24,0 0 0 8px #FF6B3D,0 16px 36px rgba(255,107,61,.35);transform:scale(1.1)" if f else "background:#222636;color:#F4F2EE"
        return f'<div style="width:{size}px;height:{size}px;border-radius:26px;display:flex;align-items:center;justify-content:center;{st}">{icon(ic,34,2.2)}</div>'
    return f"""
<div class="fill" style="{art(m['a'])}"></div>
<div class="fill" style="background:linear-gradient(0deg,rgba(0,0,0,.65) 0%,transparent 40%)"></div>
<div style="position:absolute;right:96px;top:54px;display:flex;align-items:center;gap:14px;background:rgba(14,16,22,.8);border-radius:20px;padding:12px 22px"><span class="meta" style="color:#D6D8E0">Ends 21:22</span><span class="sora" style="font-size:28px;font-weight:600">20:41</span></div>
<div style="position:absolute;left:96px;right:96px;bottom:54px;height:286px;border-radius:36px;background:rgba(23,26,36,.92);padding:28px 40px;box-sizing:border-box;display:flex;flex-direction:column;gap:22px">
  <div style="display:flex;align-items:center;gap:18px">{j_mark(44)}<span class="sora" style="font-size:36px;font-weight:700">{m['t']}</span><span class="meta">{m['y']} · {m['r']}</span></div>
  <div style="display:flex;align-items:center;gap:24px">
    <span class="sora" style="font-size:26px;font-weight:600;width:120px">1:12:40</span>
    <div style="flex:1;position:relative;height:10px;border-radius:5px;background:#2C3142"><div style="width:62%;height:100%;border-radius:5px;background:#FF6B3D"></div><div style="position:absolute;left:62%;top:50%;width:28px;height:28px;margin:-14px 0 0 -14px;border-radius:14px;background:#F4F2EE;box-shadow:0 0 0 5px rgba(255,107,61,.4)"></div></div>
    <span class="meta" style="width:120px;text-align:right">−41:20</span>
  </div>
  <div style="display:flex;gap:22px;align-items:center;justify-content:center;position:relative">{b('back')}{b('pause',True)}{b('fwd')}
    <div class="btn r" style="position:absolute;right:0;height:64px">{icon('audio',28)}English 5.1</div></div>
</div>
{ann(980,664,"◆ Initial focus: Play/Pause · ← → buttons · auto-hides after 5 s")}
{safe()}
"""

def j_focus():
    ch = CHANNELS[5]
    return f"""
<div class="sora" style="position:absolute;left:96px;top:54px;font-size:48px;font-weight:700">Focus states</div>
<div style="position:absolute;left:96px;top:118px;font-size:24px;color:#A9AEBD">Unfocused → focused. Focus = an Ember ring with a gap, a warm under-glow and a springy lift (1.07, slight overshoot).</div>
<div style="position:absolute;left:96px;top:200px;display:flex;gap:64px;align-items:flex-end">
  <div style="display:flex;flex-direction:column;gap:22px"><div class="card" style="width:240px;height:360px"><div class="fill" style="{art(7)}"></div><div class="ptitle">Kestrel Street</div></div><div class="meta">Poster · rest</div></div>
  <div style="display:flex;flex-direction:column;gap:22px"><div class="card efoc" style="width:240px;height:360px"><div class="fill" style="{art(7)}"></div><div class="ptitle">Kestrel Street</div></div><div class="meta" style="color:#F4F2EE">Poster · focused</div></div>
</div>
<div style="position:absolute;left:820px;top:200px;display:flex;flex-direction:column;gap:40px">
  <div style="display:flex;gap:44px;align-items:center"><div class="btn r">Details</div><div class="btn e efoc">{icon('play',26)}Play</div><span class="meta">Buttons</span></div>
  <div style="display:flex;gap:6px;align-items:center;align-self:flex-start;padding:8px;border-radius:22px" class="surf"><div style="height:56px;padding:0 28px;display:flex;align-items:center;font-size:27px;font-weight:600;color:#A9AEBD">Live</div><div style="position:relative;height:56px;padding:0 28px;border-radius:16px;background:#222636;display:flex;align-items:center;font-size:27px;font-weight:600">Movies<i style="position:absolute;left:50%;bottom:6px;width:20px;height:5px;margin-left:-10px;border-radius:3px;background:#FF6B3D"></i></div><div style="height:56px;padding:0 28px;border-radius:16px;background:#F4F2EE;color:#0E1016;display:flex;align-items:center;font-size:27px;font-weight:600;transform:scale(1.06)">Series</div></div>
  <span class="meta" style="margin-top:-28px">Tab: idle · selected (Ember capsule) · focused (light chip)</span>
  <div style="display:flex;gap:30px">
    <div style="width:420px;height:96px;border-radius:22px;display:flex;align-items:center;gap:18px;padding:0 22px"><span class="sora" style="font-size:34px;font-weight:700;color:#5D6378">106</span><span style="font-size:28px;font-weight:600;color:#D6D8E0">Kite Kids</span></div>
    <div style="width:420px;height:96px;border-radius:22px;display:flex;align-items:center;gap:18px;padding:0 22px;background:#222636;box-shadow:0 0 0 4px #0E1016,0 0 0 8px #FF6B3D;transform:scale(1.03)"><span class="sora" style="font-size:34px;font-weight:700;color:#FF6B3D">106</span><span style="font-size:28px;font-weight:600">Kite Kids</span></div>
  </div>
</div>
<div class="sora" style="position:absolute;left:96px;top:700px;font-size:30px;font-weight:600">Live channel banner (player, on zap)</div>
<div class="surf" style="position:absolute;left:96px;top:756px;width:1060px;height:176px;border-radius:32px;display:flex;align-items:center;gap:28px;padding:0 32px;box-sizing:border-box">
  <div class="sora" style="font-size:60px;font-weight:700;color:#FF6B3D;width:130px">{ch[0]}</div>
  <div class="logo" style="width:112px;height:76px;background:{ch[2]};font-size:28px">{mono(ch[1])}</div>
  <div style="flex:1;display:flex;flex-direction:column;gap:10px">
    <div style="display:flex;gap:14px;align-items:center"><span class="sora" style="font-size:32px;font-weight:700">{ch[1]}</span><span class="pill live">● LIVE</span></div>
    <div style="font-size:26px">{ch[3]} <span style="color:#A9AEBD">· until 09:00 · then {ch[6]}</span></div>
    <div class="prog" style="height:6px"><i style="width:66%"></i></div>
  </div>
</div>
<div style="position:absolute;left:1260px;top:700px;width:564px;display:flex;flex-direction:column;gap:20px">
  <div style="display:flex;gap:18px;align-items:center">{j_mark(56)}<span class="sora" style="font-size:40px;font-weight:700">jbos</span><span class="sora" style="font-size:30px;font-weight:600;color:#A9AEBD;margin-left:12px">D-pad map · Home</span></div>
  {g_map(stroke="#5D6378", box="#222636", hi="#FF6B3D", hitext="#1A0B05", r=16)}
</div>
{safe()}
"""

def j_spec():
    sw = [("#0E1016", "Ink"), ("#171A24", "Surface"), ("#222636", "Raised"), ("#2C3142", "Track"),
          ("#F4F2EE", "Text"), ("#A9AEBD", "Secondary"), ("#FF6B3D", "Ember · accent"), ("#1A0B05", "On Ember")]
    sws = "".join(f'<div><div style="height:84px;border-radius:18px;border:1px solid #2C3142;background:{h}"></div><div style="font-size:20px;margin-top:8px;font-weight:600">{n}</div><div style="font-size:20px;color:#A9AEBD;font-family:monospace">{h}</div></div>' for h, n in sw)
    return f"""
<div class="spec" style="position:absolute;left:96px;top:54px;right:96px;bottom:54px;display:grid;grid-template-columns:repeat(3,minmax(0,1fr));column-gap:64px">
 <div style="display:flex;flex-direction:column;gap:30px">
  <div style="display:flex;align-items:center;gap:20px">{j_mark(72)}<div><div class="sora" style="font-size:52px;font-weight:700;line-height:1">3 · JBOS Ember</div><div style="font-size:26px;color:#A9AEBD;margin-top:8px">A home base with its own personality.</div></div></div>
  <div><h3>Rationale</h3><p>JBOS is a personal home screen, not a streaming service, so it should feel like your place: warm, a little playful, and recognisable at a glance. A single Ember accent marks “you are here” (focus, the selected tab, progress, live), on calm ink surfaces that work with any provider's mismatched art. Live TV leads, with an On now stack on Home, because that is what IPTV users open first. Rounded, chunky surfaces and a springy lift give it a motion character of its own while keeping tvOS calm.</p></div>
  <div><h3>Fonts · Sora + Inter (both SIL OFL)</h3><p>Sora (geometric, variable) for headings, channel numbers and the wordmark gives the brand its voice. Inter carries body and metadata for legibility at 24 px. ~100 KB + ~320 KB.</p></div>
 </div>
 <div style="display:flex;flex-direction:column;gap:30px">
  <div><h3>Palette</h3><div style="display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:18px 16px">{sws}</div></div>
  <div><h3>Type scale · px @1080p / sp</h3><ul style="list-style:none;padding:0">
   <li><b>Display</b> 96 / 48 · Sora Bold</li><li><b>Spotlight title</b> 76 / 38 · Sora Bold</li><li><b>Headline</b> 42 / 21 · Sora Bold</li><li><b>Row header / numbers</b> 32–36 / 16–18 · Sora SemiBold</li><li><b>Body</b> 28 / 14 · Inter</li><li><b>Meta (minimum)</b> 24 / 12 · Inter Medium</li></ul></div>
  <div><h3>Radii &amp; spacing</h3><p>Buttons 20 px (10 dp) · cards &amp; rows 22–24 px · panels 32–36 px · logo 15/48. 8 px grid, 40 px gutters, 96 / 54 px safe margins.</p></div>
 </div>
 <div style="display:flex;flex-direction:column;gap:30px">
  <div><h3>Focus</h3><p>4 px ink gap + 4 px Ember #FF6B3D ring, Ember-tinted under-glow, lift −6 px, scale 1.07 (rows 1.03). Selected-but-not-focused: Raised surface + a small Ember capsule. Focused channel number turns Ember.</p></div>
  <div><h3>Motion</h3><p>Focus uses a spring: dampingRatio 0.72, stiffness 380 (about 240 ms, ~3% overshoot) · unfocus 140 ms ease-out, no overshoot · the tab capsule slides with the same spring · content swaps cross-fade 180 ms. Nothing loops; overshoot is off when Android's animation scale is 0.</p></div>
  <div><h3>Performance</h3><ul>
   <li>Solid surfaces, no glass. Cheapest of the three to draw.</li>
   <li>The detail page's soft art glow is a pre-blurred, 1/16-size bitmap at 45% (cached), not a live blur.</li>
   <li>Ring + glow only on the focused item (border + one pre-rendered glow bitmap).</li>
   <li>Player dock is 92% opaque over video, so no blur is needed.</li>
   <li>Risk: Ember must stay the only accent; channel logos bring their own colour.</li></ul></div>
 </div>
</div>
"""

# ---------------------------------------------------------------- assembly
DIRECTIONS = [
    dict(key="glass", file="01-glass", name="Glass", css=G_CSS,
         fonts="family=Inter:wght@400;500;600;700;800",
         screens=[("Home", g_home), ("Live TV", g_live), ("Movie detail", g_detail), ("Player overlay", g_player), ("Focus states", g_focus), ("Spec", g_spec)]),
    dict(key="cinematic", file="02-cinematic", name="Cinematic", css=C_CSS,
         fonts="family=Instrument+Serif:ital@0;1&family=Inter:wght@400;500;600;700",
         screens=[("Home", c_home), ("Live TV", c_live), ("Movie detail", c_detail), ("Player overlay", c_player), ("Focus states", c_focus), ("Spec", c_spec)]),
    dict(key="ember", file="03-jbos-ember", name="JBOS Ember", css=J_CSS,
         fonts="family=Inter:wght@400;500;600;700&family=Sora:wght@400;600;700",
         screens=[("Home", j_home), ("Live TV", j_live), ("Movie detail", j_detail), ("Player overlay", j_player), ("Focus states", j_focus), ("Spec", j_spec)]),
]

def font_link(q):
    return f'<link rel="stylesheet" href="https://fonts.googleapis.com/css2?{q.replace("&", "&amp;")}&amp;display=swap">'

def standalone(d, idx):
    secs = ""
    for title, fn in d["screens"]:
        secs += f'<section><h2>{d["name"]} · {title}</h2><div class="tv">{fn()}</div></section>\n'
    return f"""<!doctype html>
<html lang="en"><head><meta charset="utf-8"><title>JBOS direction {idx} · {d['name']}</title>
<link rel="preconnect" href="https://fonts.googleapis.com">{font_link(d['fonts'])}
<style>
body{{margin:0;background:#202227;font-family:Inter,system-ui,sans-serif}}
section{{width:1920px;margin:0 auto 80px}}
section h2{{color:#E6E7EA;font:600 28px Inter,sans-serif;margin:40px 0 16px}}
.toggle{{position:fixed;right:16px;top:16px;z-index:999;font:600 16px Inter,sans-serif;background:#FFD60A;border:0;border-radius:8px;padding:10px 14px;cursor:pointer}}
{d['css']}
{NOTES_CSS}
</style></head>
<body>
<button class="toggle" onclick="document.body.classList.toggle('hideNotes')">Toggle annotations</button>
{secs}
</body></html>
"""

def dc_file(d, title, fn):
    return f"""<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>{d['name']} · {title}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
{font_link(d['fonts'])}
<style>
body{{margin:0}}
{d['css']}
{NOTES_CSS}
</style>
</helmet>
<div class="tv {{{{notesCls}}}}">{fn()}</div>
</x-dc>
<script type="text/x-dc" data-dc-script data-props='{{"showNotes":{{"editor":"boolean","default":true}},"$preview":{{"width":1920,"height":1080}}}}'>
class Component extends DCLogic {{
  renderVals() {{
    return {{ notesCls: (this.props.showNotes ?? true) ? '' : 'hideNotes' }};
  }}
}}
</script>
</body>
</html>
"""

def main():
    for i, d in enumerate(DIRECTIONS, 1):
        with open(os.path.join(HERE, d["file"] + ".html"), "w") as f:
            f.write(standalone(d, i))
    if "--canvas" in sys.argv:
        root = sys.argv[sys.argv.index("--canvas") + 1]
        os.makedirs(os.path.join(root, "project"), exist_ok=True)
        boards, order, notes = {}, [], {}
        W, H, GX, GY = 1920, 1080, 80, 420
        for r, d in enumerate(DIRECTIONS):
            y = r * (H + GY)
            notes[f"t{r+1}"] = {"x": 0, "y": y - 250, "text": f"{r+1} · {d['name']}", "kind": "title1", "maxW": 6 * W + 5 * GX}
            for c, (title, fn) in enumerate(d["screens"]):
                p = f"{d['key']}-{title.lower().replace(' ', '-')}.dc.html"
                if r == 0 and c == 0:
                    p = "Main.dc.html"
                boards[p] = {"x": c * (W + GX), "y": y, "w": W, "h": H, "title": f"{d['name']} · {title}"}
                order.append(p)
                with open(os.path.join(root, "project", p), "w") as f:
                    f.write(dc_file(d, title, fn))
        canvas = {"v": 3, "createdOnFiles": {"v": 1, "at": datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")},
                  "title": "JBOS redesign directions", "launch": {"view": "canvas"}, "pages": [], "boards": boards,
                  "order": order, "notes": notes, "designSystems": []}
        with open(os.path.join(root, "project", "canvas.json"), "w") as f:
            json.dump(canvas, f, indent=1)
        print("\n".join(order))

if __name__ == "__main__":
    main()
