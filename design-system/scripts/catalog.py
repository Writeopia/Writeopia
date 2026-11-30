"""The local catalog of the design system: one HTML file, built from the tokens by build.py.

Everything on the page is drawn with the generated CSS variables, so what you see is what the
tokens say. The components are HTML copies of the SwiftUI ones in WrDesign (same tokens, same
sizes); the real ones are in the SwiftUI gallery.
"""
import html
import json

ICONS = {
    "lock": '<path d="M7 11V8a5 5 0 0 1 10 0v3"/><rect x="5" y="11" width="14" height="10" rx="2"/>',
    "cloud": '<path d="M7 18h10a4 4 0 0 0 .5-7.97A6 6 0 0 0 6.1 9.5 4.25 4.25 0 0 0 7 18z"/>',
    "home": '<path d="M4 11l8-7 8 7v9h-5v-6H9v6H4z"/>',
    "star": '<path d="M12 4l2.5 5.2 5.5.8-4 3.9 1 5.6-5-2.7-5 2.7 1-5.6-4-3.9 5.5-.8z"/>',
    "search": '<circle cx="11" cy="11" r="6"/><path d="M20 20l-4.5-4.5"/>',
    "graph": '<circle cx="6" cy="6" r="2.5"/><circle cx="18" cy="8" r="2.5"/><circle cx="10" cy="18" r="2.5"/><path d="M8 7l8 1M7 8l2 8M16.5 10l-5 6"/>',
    "folder": '<path d="M3 7a2 2 0 0 1 2-2h4l2 2h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z"/>',
    "check": '<path d="M5 12.5l4.5 4.5L19 7.5"/>',
    "sparkle": '<path d="M12 3l1.8 5.2L19 10l-5.2 1.8L12 17l-1.8-5.2L5 10l5.2-1.8z"/>',
    "cpu": '<rect x="6" y="6" width="12" height="12" rx="2"/><path d="M9 2v4M15 2v4M9 18v4M15 18v4M2 9h4M2 15h4M18 9h4M18 15h4"/>',
    "plus": '<path d="M12 5v14M5 12h14"/>',
    "doc": '<path d="M7 3h7l4 4v14H7z"/><path d="M14 3v4h4"/>',
}


def icon(name, size=16):
    return (f'<svg class="ic" width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" '
            f'stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">{ICONS[name]}</svg>')


def esc(s):
    return html.escape(str(s))


def fmt(v):
    if isinstance(v, dict) and "hex" in v:
        return v["hex"] + (f" · {round(v['alpha'] * 100)}%" if v.get("alpha", 1) != 1 else "")
    if isinstance(v, dict) and "unit" in v:
        return f"{v['value']:g}{v['unit']}"
    return json.dumps(v)


def color_section(tokens):
    groups = {}
    for path, t in tokens.items():
        if path.startswith("color."):
            groups.setdefault(path.split(".")[1], []).append((path, t))
    out = []
    for g, rows in groups.items():
        cards = []
        for path, t in rows:
            var = "--wr-" + path.replace(".", "-")
            cards.append(f'''<div class="swatch">
  <div class="chip-pair"><span class="half light" style="background:{_css(t['value'])}"></span><span class="half dark" style="background:{_css(t.get('dark', t['value']))}"></span></div>
  <div class="sw-live" style="background:var({var})"></div>
  <div class="sw-meta"><code>{esc(path[6:].replace('.', '/'))}</code>
  <span>{esc(fmt(t['value']))}</span><span>{esc(fmt(t.get('dark', t['value'])))}</span></div></div>''')
        out.append(f'<h3>{esc(g)}</h3><div class="swatches">{"".join(cards)}</div>')
    return "".join(out)


def _css(c):
    h = int(c["hex"][1:], 16)
    a = c.get("alpha", 1)
    return f"rgba({h >> 16},{(h >> 8) & 255},{h & 255},{a})"


def type_section(tokens):
    rows = []
    for path, t in tokens.items():
        if path.startswith("text."):
            v = t["value"]
            var = "--wr-" + path.replace(".", "-")
            upper = ' style="text-transform:uppercase"' if path == "text.overline" else ""
            rows.append(f'''<div class="type-row"><div class="type-meta"><code>{esc(path[5:].replace('.', '/'))}</code>
<span>{v['fontSize']['value']}/{v['lineHeight']['value']} · {v['fontWeight']} · {v['letterSpacing']['value']:g}px</span></div>
<div class="type-sample"{upper}><span style="font:var({var});letter-spacing:var({var}-tracking)">Write freely, think clearly</span></div></div>''')
    return "".join(rows)


def scale_section(tokens, group, kind):
    rows = []
    for path, t in tokens.items():
        if path.split(".")[0] != group:
            continue
        v = t["value"]["value"]
        name = path.split(".", 1)[1].replace(".", "/")
        if kind == "space":
            vis = f'<span class="bar" style="width:{v}px"></span>'
        elif kind == "radius":
            vis = f'<span class="rad" style="border-radius:{min(v, 40)}px"></span>'
        else:
            vis = f'<span class="bar sz" style="width:{min(v, 320)}px"></span>'
        rows.append(f'<div class="scale-row"><code>{esc(name)}</code><span class="num">{v:g}</span>{vis}</div>')
    return "".join(rows)


def elevation_section(tokens):
    return "".join(
        f'<div class="elev" style="box-shadow:var(--wr-elevation-{p.split(".")[1]})"><code>elevation/{p.split(".")[1]}</code>'
        f'<span>{esc(t.get("description", ""))}</span></div>'
        for p, t in tokens.items() if p.startswith("elevation."))


def motion_section(tokens):
    eas = {p.split(".")[-1]: t for p, t in tokens.items() if p.startswith("motion.easing.")}
    rows = []
    for p, t in tokens.items():
        if p.startswith("motion.duration."):
            n = p.split(".")[-1]
            rows.append(f'''<div class="motion-row"><code>duration/{n}</code><span class="num">{t["value"]["value"]}ms</span>
<div class="track"><span class="ball" style="transition-duration:var(--wr-motion-duration-{n})"></span></div>
<span class="desc">{esc(t.get("description", ""))}</span></div>''')
    easing = "".join(f'<div class="ease"><code>easing/{n}</code><span>{esc(", ".join(f"{x:g}" for x in t["value"]))}</span><span class="desc">{esc(t.get("description", ""))}</span></div>' for n, t in eas.items())
    return f'<p class="note">Proposta: o código v4 tinha 13 durações soltas; estes passos cobrem todas. Passe o mouse (ou toque) nas faixas.</p><div class="motion">{"".join(rows)}</div><div class="eases">{easing}</div>'


def density_section(tokens):
    rows = []
    for p, t in tokens.items():
        if p.startswith("density.") and t["type"] == "dimension":
            rows.append(f'<tr><td><code>{esc(p[8:].replace(".", "/"))}</code></td><td>{fmt(t["value"])}</td><td>{fmt(t.get("touch"))}</td><td>{esc(t.get("description", ""))}</td></tr>')
        if p.startswith("density.text"):
            rows.append(f'<tr><td><code>{esc(p[8:].replace(".", "/"))}</code></td><td>{t["value"]["fontSize"]["value"]}/{t["value"]["fontWeight"]}</td><td>{t["touch"]["fontSize"]["value"]}/{t["touch"]["fontWeight"]}</td><td></td></tr>')
    return f'<table class="tbl"><tr><th>Token</th><th>Ponteiro (Mac)</th><th>Toque (iPhone, iPad)</th><th></th></tr>{"".join(rows)}</table>'


def button(label, kind="secondary", size="md", extra=""):
    return f'<button class="wr-btn {kind} {size}" {extra}>{esc(label)}</button>'


def pill(label, kind):
    return f'<span class="wr-pill {kind}"><i></i>{esc(label)}</span>'


def component(name, swift, body, note=""):
    return (f'<section class="comp"><header><h3>{esc(name)}</h3><code>{esc(swift)}</code></header>'
            f'{f"<p class=note>{esc(note)}</p>" if note else ""}<div class="stage">{body}</div></section>')


def space_card(kind, hl=False):
    priv = kind == "private"
    status = pill("No computador", "neutral") if priv else pill("Online", "accent")
    models = "" if priv else '<div class="ovl">AI models</div><div class="row gap8"><span class="wr-chip">gemini-2.5</span><span class="wr-chip">claude</span></div>'
    benefits = (["Nada sai deste computador", "Funciona sem internet", "IA local opcional"] if priv
                else ["Sincroniza entre seus aparelhos", "IA na nuvem", "Compartilhe workspaces"])
    return f'''<div class="wr-space {'hl' if hl else ''}" data-space="{kind}">
  <div class="row between"><span class="tile {'acc' if not priv else ''}">{icon('lock' if priv else 'cloud', 18)}</span>{status}</div>
  <div class="eyebrow {'acc' if not priv else ''}">{'Private space' if priv else 'Open space'}</div>
  <div class="t-heading-large">{'Só no seu computador' if priv else 'Em todo lugar'}</div>
  <div class="t-body-medium sec">{'Documentos em uma pasta sua, sem conta.' if priv else 'Uma conta, seus documentos em todos os aparelhos.'}</div>
  {models}
  <div class="wr-divider"></div>
  {''.join(f'<div class="wr-check">{icon("check", 12)}<span>{b}</span></div>' for b in benefits)}
  <div class="grow"></div>
  {button('Usar o espaço privado' if priv else 'Entrar ou criar conta', 'primary' if hl else 'secondary', 'md', 'style="width:100%"')}
  <div class="foot">{'Você pode mudar depois.' if priv else 'Plano premium.'}</div>
</div>'''


def components_section():
    c = []
    c.append(component("Button", "WrButton · v4/Button", f'''
<div class="grid-btn">
 <span></span><b>md · 32</b><b>lg · 40</b><b>desabilitado</b>
 {''.join(f"<span class=lbl>{k}</span>{button('Continuar', k)}{button('Continuar', k, 'lg')}{button('Continuar', k, 'md', 'disabled')}" for k in ('primary', 'secondary', 'ghost', 'danger'))}
</div>''', "Hover e pressionado usam accent/hover, accent/pressed, bg/hover, bg/pressed; duração motion/instant."))
    c.append(component("Pill", "WrPill · v4/Pill", " ".join(pill(t, k) for t, k in (("Pronto", "success"), ("Atenção", "warning"), ("Info", "info"), ("Erro", "danger"), ("Online", "accent"), ("IA", "ai"), ("Neutro", "neutral")))))
    c.append(component("Chip, CheckItem, Divider", "WrChip · WrCheckItem · WrDivider",
                       f'<div class="col gap12"><div class="row gap8"><span class="wr-chip">llama3.2:3b</span><span class="wr-chip">gemma3</span></div><div class="wr-check">{icon("check", 12)}<span>Funciona sem internet</span></div><div class="wr-divider" style="width:280px"></div></div>'))
    c.append(component("Progress, Spinner, StatusBanner", "WrProgressBar · WrSpinner · WrStatusBanner",
                       '<div class="col gap12" style="width:360px"><div class="wr-progress"><span style="width:62%"></span></div><div class="wr-banner"><span class="wr-spinner"></span>Sincronizando 12 de 40 documentos…</div></div>'))
    c.append(component("OptionCard", "WrOptionCard · v4/OptionCard", f'''<div class="col gap8" style="width:440px">
<label class="wr-option sel"><span class="wr-radio on"></span><span class="tile sm ai">{icon('sparkle')}</span><span class="col"><b class="t-heading-small">Apple Intelligence</b><span class="t-body-small sec">No aparelho, sem configurar nada.</span><span class="row gap8 mt4">{pill('Disponível', 'success')}</span></span></label>
<label class="wr-option"><span class="wr-radio"></span><span class="tile sm">{icon('cpu')}</span><span class="col"><b class="t-heading-small">IA local</b><span class="t-body-small sec">Ollama ou llmman neste computador.</span></span></label></div>''',
                       "Selecionado: accent/subtle + borda accent 1.5; hover: border/strong."))
    c.append(component("Sidebar: NavItem, SectionLabel, Avatar, ShortcutBadge", "WrNavItem · WrSectionLabel · WrAvatar · WrShortcutBadge", f'''
<div class="wr-sidebar">
 <div class="row gap8 switch"><span class="wr-avatar acc">MW</span><span class="col"><b class="t-label-large">Muglabs</b><span class="t-body-xsmall ter">Workspace</span></span></div>
 <div class="wr-nav">{icon('search')}<span>Search</span><span class="wr-kbd">⌘K</span></div>
 <div class="wr-nav sel">{icon('home')}<span>Home</span></div>
 <div class="wr-nav">{icon('star')}<span>Favorites</span></div>
 <div class="wr-nav">{icon('graph')}<span>Graph</span></div>
 <div class="wr-section row between"><span>Folders</span>{icon('plus', 14)}</div>
 <div class="wr-tree">{icon('folder', 14)}<span>Ideias</span></div>
 <div class="wr-tree">{icon('folder', 14)}<span>Projetos</span></div>
 <div class="grow"></div>
 <div class="row gap8"><span class="wr-avatar round">M</span><span class="t-label-medium">Murilo</span></div>
</div>''', "Mude a densidade lá em cima para ver as linhas de toque (44 pt) e o texto um passo maior."))
    c.append(component("Card e EmptyState", "WrCard · WrEmptyState", f'''<div class="wr-card" style="width:420px"><div class="col center gap8" style="text-align:center">
<span class="tile">{icon('doc', 18)}</span><b class="t-heading-medium">Nenhum documento ainda</b><span class="t-body-medium sec">Crie o primeiro ou importe uma pasta.</span><div class="row gap8 mt8">{button('Importar')}{button('Novo documento', 'primary')}</div></div></div>'''))
    c.append(component("SpaceCard + lanterna", "WrSpaceCard · LanternLight (efeito)", f'''
<div class="room" id="room"><div class="shade"></div><div class="glow"></div>
 <div class="room-cards">{space_card('private')}{space_card('open')}</div></div>''',
                       "Passe o mouse num cartão: no aberto a luz acende e segue o ponteiro; no privado o quarto escurece e sobra um feixe estreito. Os números vêm de effect/lantern."))
    return "".join(c)


CSS = r"""
*{box-sizing:border-box}
html{background:var(--wr-color-bg-app);color:var(--wr-color-text-primary)}
body{margin:0;font:var(--wr-text-body-medium);-webkit-font-smoothing:antialiased;background:var(--wr-color-bg-app)}
code{font:var(--wr-text-code);color:var(--wr-color-text-secondary)}
.top{position:sticky;top:0;z-index:5;display:flex;gap:16px;align-items:center;flex-wrap:wrap;padding:12px 24px;background:var(--wr-color-bg-app);border-bottom:1px solid var(--wr-color-border-subtle)}
.top h1{font:var(--wr-text-heading-medium);letter-spacing:var(--wr-text-heading-medium-tracking);margin:0;flex:1;display:flex;gap:10px;align-items:center}
.seg{display:inline-flex;background:var(--wr-color-bg-hover);border-radius:var(--wr-radius-md);padding:2px}
.seg button{border:0;background:none;color:var(--wr-color-text-secondary);font:var(--wr-text-label-medium);padding:5px 10px;border-radius:6px;cursor:pointer}
.seg button.on{background:var(--wr-color-bg-raised);color:var(--wr-color-text-primary);box-shadow:var(--wr-elevation-raised)}
.layout{display:grid;grid-template-columns:200px 1fr;max-width:1280px;margin:0 auto}
nav.toc{position:sticky;top:64px;align-self:start;padding:24px 8px 24px 24px;display:flex;flex-direction:column;gap:2px}
nav.toc a{color:var(--wr-color-text-secondary);text-decoration:none;padding:5px 10px;border-radius:var(--wr-radius-md);font:var(--wr-text-body-small)}
nav.toc a:hover{background:var(--wr-color-bg-hover)}
nav.toc .grp{font:var(--wr-text-overline);letter-spacing:var(--wr-text-overline-tracking);text-transform:uppercase;color:var(--wr-color-text-tertiary);padding:14px 10px 4px}
main{padding:24px;min-width:0}
.canvas{background:var(--wr-color-bg-canvas);border-radius:var(--wr-radius-lg);padding:32px;margin-bottom:24px}
.canvas>h2{font:var(--wr-text-heading-xl);letter-spacing:var(--wr-text-heading-xl-tracking);margin:0 0 4px}
.canvas>.lead{color:var(--wr-color-text-secondary);margin:0 0 24px}
h3{font:var(--wr-text-overline);letter-spacing:var(--wr-text-overline-tracking);text-transform:uppercase;color:var(--wr-color-text-tertiary);margin:24px 0 10px}
.note{font:var(--wr-text-body-small);color:var(--wr-color-text-tertiary);margin:0 0 12px}
.swatches{display:grid;grid-template-columns:repeat(auto-fill,minmax(180px,1fr));gap:12px}
.swatch{border:1px solid var(--wr-color-border-subtle);border-radius:var(--wr-radius-lg);overflow:hidden;background:var(--wr-color-bg-raised)}
.chip-pair{display:flex;height:28px}.half{flex:1}
.sw-live{height:36px;border-top:1px solid var(--wr-color-border-subtle);border-bottom:1px solid var(--wr-color-border-subtle)}
.sw-meta{padding:8px 10px;display:flex;flex-direction:column;gap:2px;font:var(--wr-text-body-xsmall);color:var(--wr-color-text-tertiary)}
.sw-meta code{color:var(--wr-color-text-primary)}
.type-row{display:grid;grid-template-columns:220px 1fr;gap:16px;align-items:baseline;padding:10px 0;border-bottom:1px solid var(--wr-color-border-subtle)}
.type-meta{display:flex;flex-direction:column;font:var(--wr-text-body-xsmall);color:var(--wr-color-text-tertiary)}
.type-sample{overflow:hidden;white-space:nowrap;text-overflow:ellipsis}
.scale-row,.motion-row{display:grid;grid-template-columns:140px 50px 1fr;gap:12px;align-items:center;padding:6px 0}
.num{font:var(--wr-text-label-small);color:var(--wr-color-text-tertiary);text-align:right}
.bar{height:12px;background:var(--wr-color-accent-subtle);border:1px solid var(--wr-color-accent-border);border-radius:2px;display:block}
.bar.sz{background:var(--wr-color-bg-hover);border-color:var(--wr-color-border-default)}
.rad{width:64px;height:40px;background:var(--wr-color-accent-subtle);border:1.5px solid var(--wr-color-accent);display:block}
.elevs{display:grid;grid-template-columns:repeat(auto-fill,minmax(200px,1fr));gap:24px;padding:16px;background:var(--wr-color-bg-subtle);border-radius:var(--wr-radius-lg)}
.elev{background:var(--wr-color-bg-raised);border-radius:var(--wr-radius-lg);padding:20px;height:110px;display:flex;flex-direction:column;gap:6px;font:var(--wr-text-body-small);color:var(--wr-color-text-secondary)}
.motion-row{grid-template-columns:140px 60px 1fr 1fr}
.track{height:24px;background:var(--wr-color-bg-subtle);border-radius:999px;position:relative}
.ball{position:absolute;left:4px;top:4px;width:16px;height:16px;border-radius:50%;background:var(--wr-color-accent);transition-property:left;transition-timing-function:var(--wr-motion-easing-standard)}
.motion:hover .ball,.motion.go .ball{left:calc(100% - 20px)}
.desc{font:var(--wr-text-body-xsmall);color:var(--wr-color-text-tertiary)}
.eases{display:grid;grid-template-columns:repeat(auto-fill,minmax(220px,1fr));gap:12px;margin-top:16px}
.ease{display:flex;flex-direction:column;gap:2px;padding:12px;border:1px solid var(--wr-color-border-subtle);border-radius:var(--wr-radius-md);font:var(--wr-text-body-xsmall)}
.tbl{border-collapse:collapse;width:100%}.tbl td,.tbl th{text-align:left;padding:8px;border-bottom:1px solid var(--wr-color-border-subtle);font:var(--wr-text-body-small)}
.tbl th{font:var(--wr-text-label-small);color:var(--wr-color-text-tertiary)}
.comp{border:1px solid var(--wr-color-border-subtle);border-radius:var(--wr-radius-lg);margin-bottom:16px;overflow:hidden}
.comp header{display:flex;justify-content:space-between;align-items:baseline;gap:12px;padding:12px 16px;border-bottom:1px solid var(--wr-color-border-subtle);flex-wrap:wrap}
.comp header h3{margin:0}
.comp>.note{padding:10px 16px 0;margin:0}
.stage{padding:24px;background:var(--wr-color-bg-app);display:flex;gap:16px;flex-wrap:wrap;align-items:flex-start;overflow-x:auto}
.row{display:flex;align-items:center}.col{display:flex;flex-direction:column}.between{justify-content:space-between}.center{align-items:center}
.gap8{gap:8px}.gap12{gap:12px}.mt4{margin-top:4px}.mt8{margin-top:8px}.grow{flex:1}
.sec{color:var(--wr-color-text-secondary)}.ter{color:var(--wr-color-text-tertiary)}
.t-heading-large{font:var(--wr-text-heading-large);letter-spacing:var(--wr-text-heading-large-tracking)}
.t-heading-medium{font:var(--wr-text-heading-medium);letter-spacing:var(--wr-text-heading-medium-tracking)}
.t-heading-small{font:var(--wr-text-heading-small)}.t-body-medium{font:var(--wr-text-body-medium)}.t-body-small{font:var(--wr-text-body-small)}
.t-body-xsmall{font:var(--wr-text-body-xsmall)}.t-label-large{font:var(--wr-text-label-large)}.t-label-medium{font:var(--wr-text-label-medium)}
/* components */
.grid-btn{display:grid;grid-template-columns:80px repeat(3,auto);gap:12px 16px;align-items:center;font:var(--wr-text-label-small);color:var(--wr-color-text-tertiary)}
.wr-btn{font:var(--wr-text-label-medium);height:var(--wr-size-control-md);padding:0 var(--wr-space-150);border-radius:var(--wr-radius-md);border:1px solid transparent;cursor:pointer;transition:background var(--wr-motion-duration-instant) var(--wr-motion-easing-enter);white-space:nowrap}
.wr-btn.lg{font:var(--wr-text-label-large);height:var(--wr-size-control-lg);padding:0 var(--wr-space-200)}
.wr-btn:disabled{opacity:.4;cursor:default}
.wr-btn.primary{background:var(--wr-color-accent-base);color:var(--wr-color-text-on-accent)}
.wr-btn.primary:hover:not(:disabled){background:var(--wr-color-accent-hover)}.wr-btn.primary:active:not(:disabled){background:var(--wr-color-accent-pressed)}
.wr-btn.secondary{background:var(--wr-color-bg-hover);color:var(--wr-color-text-primary);border-color:var(--wr-color-border-subtle)}
.wr-btn.secondary:active:not(:disabled){background:var(--wr-color-bg-pressed)}
.wr-btn.ghost{background:transparent;color:var(--wr-color-text-primary)}
.wr-btn.ghost:hover:not(:disabled){background:var(--wr-color-bg-hover)}.wr-btn.ghost:active:not(:disabled){background:var(--wr-color-bg-pressed)}
.wr-btn.danger{background:transparent;color:var(--wr-color-danger-base);border-color:var(--wr-color-danger-base)}
.wr-btn.danger:hover:not(:disabled){background:var(--wr-color-danger-subtle)}
.wr-pill{display:inline-flex;align-items:center;gap:var(--wr-space-50);font:var(--wr-text-label-small);padding:2px var(--wr-space-100);border-radius:999px}
.wr-pill i{width:6px;height:6px;border-radius:50%;background:currentColor}
.wr-pill.success{color:var(--wr-color-success-base);background:var(--wr-color-success-subtle)}
.wr-pill.warning{color:var(--wr-color-warning-base);background:var(--wr-color-warning-subtle)}
.wr-pill.info{color:var(--wr-color-info-base);background:var(--wr-color-info-subtle)}
.wr-pill.danger{color:var(--wr-color-danger-base);background:var(--wr-color-danger-subtle)}
.wr-pill.accent{color:var(--wr-color-accent-on-subtle);background:var(--wr-color-accent-subtle)}
.wr-pill.ai{color:var(--wr-color-ai-on-subtle);background:var(--wr-color-ai-subtle)}
.wr-pill.neutral{color:var(--wr-color-text-secondary);background:var(--wr-color-bg-hover)}
.wr-chip{font:var(--wr-text-code);color:var(--wr-color-text-secondary);background:var(--wr-color-bg-hover);padding:var(--wr-space-50) 10px;border-radius:999px}
.wr-check{display:flex;gap:var(--wr-space-100);align-items:center;font:var(--wr-text-body-small);color:var(--wr-color-text-secondary)}
.wr-check .ic{color:var(--wr-color-accent-base)}
.wr-divider{height:1px;background:var(--wr-color-border-subtle);margin:var(--wr-space-300) 0}
.col>.wr-divider{margin:0}
.wr-progress{height:6px;border-radius:999px;background:var(--wr-color-bg-sunken);overflow:hidden}.wr-progress span{display:block;height:100%;background:var(--wr-color-accent-base);border-radius:999px}
.wr-banner{display:flex;gap:var(--wr-space-100);align-items:center;padding:var(--wr-space-150) var(--wr-space-200);background:var(--wr-color-bg-subtle);border-radius:var(--wr-radius-lg);font:var(--wr-text-label-medium);color:var(--wr-color-text-secondary)}
.wr-spinner{width:14px;height:14px;border-radius:50%;border:2px solid var(--wr-color-accent-subtle);border-top-color:var(--wr-color-accent-base);animation:spin .8s linear infinite}
@keyframes spin{to{transform:rotate(360deg)}}
.tile{display:inline-grid;place-items:center;width:40px;height:40px;border-radius:var(--wr-radius-lg);background:var(--wr-color-bg-hover);color:var(--wr-color-icon-primary)}
.tile.acc{background:var(--wr-color-accent-subtle);color:var(--wr-color-accent-base)}
.tile.sm{width:32px;height:32px;border-radius:var(--wr-radius-md);color:var(--wr-color-icon-secondary);flex:none}
.tile.ai{background:var(--wr-color-ai-subtle);color:var(--wr-color-ai-base)}
.wr-option{display:flex;gap:var(--wr-space-150);align-items:flex-start;padding:var(--wr-space-200);border-radius:var(--wr-radius-lg);background:var(--wr-color-bg-raised);border:1px solid var(--wr-color-border-default);cursor:pointer;transition:border-color var(--wr-motion-duration-fast)}
.wr-option:hover{border-color:var(--wr-color-border-strong)}
.wr-option.sel{background:var(--wr-color-accent-subtle);border:1.5px solid var(--wr-color-accent-base)}
.wr-radio{width:16px;height:16px;border-radius:50%;border:1.5px solid var(--wr-color-border-strong);flex:none;margin-top:2px}
.wr-radio.on{border:5px solid var(--wr-color-accent-base)}
.wr-sidebar{width:var(--wr-size-sidebar);height:440px;padding:var(--wr-space-100);display:flex;flex-direction:column;gap:2px;background:var(--wr-color-bg-app);border:1px dashed var(--wr-color-border-default);border-radius:var(--wr-radius-md)}
.switch{padding:8px 6px 12px}
.wr-nav,.wr-tree{display:flex;gap:10px;align-items:center;height:var(--row-nav);padding:0 8px 0 10px;border-radius:var(--wr-radius-md);font:var(--nav-text);color:var(--wr-color-text-secondary);cursor:pointer}
.wr-nav .ic,.wr-tree .ic{color:var(--wr-color-icon-secondary)}
.wr-nav span:nth-of-type(1),.wr-tree span{flex:1}
.wr-nav:hover,.wr-tree:hover{background:var(--wr-color-bg-hover)}
.wr-nav.sel{background:var(--wr-color-bg-selected);color:var(--wr-color-text-primary);font:var(--nav-text-sel)}.wr-nav.sel .ic{color:var(--wr-color-icon-primary)}
.wr-tree{height:var(--row-tree);font:var(--tree-text)}
.wr-kbd{flex:none!important;font:var(--wr-text-label-small);color:var(--wr-color-text-tertiary);border:1px solid var(--wr-color-border-subtle);border-radius:var(--wr-radius-sm);padding:1px 5px}
.wr-section{font:var(--wr-text-overline);letter-spacing:var(--wr-text-overline-tracking);text-transform:uppercase;color:var(--wr-color-text-tertiary);padding:14px 10px 4px}
.wr-avatar{width:28px;height:28px;display:inline-grid;place-items:center;border-radius:var(--wr-radius-md);font:600 12px/1 var(--wr-font-family-ui)}
.wr-avatar.acc{background:var(--wr-color-accent-base);color:var(--wr-color-text-on-accent)}
.wr-avatar.round{border-radius:50%;background:var(--wr-color-bg-selected);color:var(--wr-color-text-primary)}
.wr-card{background:var(--wr-color-bg-raised);border:1px solid var(--wr-color-border-subtle);border-radius:var(--wr-radius-xl);padding:var(--wr-space-400);box-shadow:var(--wr-elevation-raised)}
.room{position:relative;width:100%;min-width:640px;padding:48px 32px;border-radius:var(--wr-radius-lg);overflow:hidden;background:var(--wr-color-bg-app)}
.shade{position:absolute;inset:0;background:linear-gradient(to bottom,rgba(0,0,0,0),rgba(0,0,0,var(--shade)));transition:background var(--wr-motion-duration-slow)}
.glow{position:absolute;top:0;left:var(--lx);width:var(--bw);height:var(--bh);transform:translate(-50%,-50%);border-radius:50%;
 background:radial-gradient(closest-side,rgba(var(--glow),.95),rgba(var(--glow),.4) 50%,rgba(var(--glow),0));filter:blur(var(--wr-effect-lantern-blur));opacity:var(--int);
 transition:opacity var(--wr-motion-duration-slow) var(--wr-motion-easing-standard),width var(--wr-motion-duration-slow),height var(--wr-motion-duration-slow),left 600ms var(--wr-motion-easing-enter)}
.room{--glow:255,255,255}
:root[data-theme=dark] .room{--glow:217,217,217}
.room-cards{position:relative;display:grid;grid-template-columns:1fr 1fr;gap:24px;max-width:760px;margin:0 auto}
.wr-space{display:flex;flex-direction:column;min-height:440px;padding:var(--wr-space-400);background:var(--wr-color-bg-raised);border:1px solid var(--wr-color-border-default);border-radius:var(--wr-radius-xl);box-shadow:var(--wr-elevation-raised);
 transition:box-shadow var(--wr-motion-duration-base) var(--wr-motion-easing-standard),opacity var(--wr-motion-duration-base),border-color var(--wr-motion-duration-base)}
.wr-space.hl{border:2px solid var(--wr-color-accent-base);box-shadow:var(--wr-elevation-dialog)}
.wr-space.dim{opacity:.6}
.eyebrow{font:var(--wr-text-overline);letter-spacing:var(--wr-text-overline-tracking);text-transform:uppercase;color:var(--wr-color-text-tertiary);margin:24px 0 6px}
.eyebrow.acc{color:var(--wr-color-accent-base)}
.ovl{font:var(--wr-text-overline);letter-spacing:var(--wr-text-overline-tracking);text-transform:uppercase;color:var(--wr-color-text-tertiary);margin:24px 0 8px}
.wr-space .wr-check{margin-bottom:10px}
.foot{font:var(--wr-text-body-small);color:var(--wr-color-text-tertiary);text-align:center;margin-top:8px}
.ic{flex:none}
@media (max-width:820px){.layout{grid-template-columns:1fr}nav.toc{display:none}main{padding:16px}.canvas{padding:20px}.type-row{grid-template-columns:1fr}.motion-row{grid-template-columns:110px 50px 1fr}.motion-row .desc{display:none}}
@media (prefers-reduced-motion:reduce){.glow{transition:opacity var(--wr-motion-duration-slow)}}
"""

JS = r"""
const root=document.documentElement;
const store={get(k){try{return localStorage.getItem(k)}catch(e){return null}},set(k,v){try{localStorage.setItem(k,v)}catch(e){}}};
function seg(id,key,apply){const el=document.getElementById(id);const v=store.get(key)||el.dataset.def;
 const set=v=>{[...el.children].forEach(b=>b.classList.toggle('on',b.dataset.v===v));apply(v);store.set(key,v)};
 el.addEventListener('click',e=>{if(e.target.dataset.v)set(e.target.dataset.v)});set(v)}
seg('theme','wr-theme',v=>{if(v==='auto')root.removeAttribute('data-theme');else root.setAttribute('data-theme',v)});
const D=__DENSITY__;
seg('density','wr-density',v=>{const t=v==='touch';
 root.style.setProperty('--row-nav',(t?D.nav[1]:D.nav[0])+'px');root.style.setProperty('--row-tree',(t?D.tree[1]:D.tree[0])+'px');
 root.style.setProperty('--nav-text',`var(--wr-text-${t?'body-large':'body-medium'})`);root.style.setProperty('--nav-text-sel',`var(--wr-text-${t?'body-large':'label-large'})`);
 root.style.setProperty('--tree-text',`var(--wr-text-${t?'body-large':'body-small'})`)});
document.querySelectorAll('.motion').forEach(m=>m.addEventListener('click',()=>m.classList.toggle('go')));
const L=__LANTERN__;const room=document.getElementById('room');
const reduce=matchMedia('(prefers-reduced-motion: reduce)').matches;
function lantern(state,x){const s=L[state];const dark=root.getAttribute('data-theme')==='dark'||(!root.getAttribute('data-theme')&&matchMedia('(prefers-color-scheme: dark)').matches);
 room.style.setProperty('--int',s.intensity);room.style.setProperty('--bw',(s.beamWidth*100)+'%');room.style.setProperty('--bh',(s.beamHeight*100)+'%');
 room.style.setProperty('--shade',dark?s.shadeDark:s.shade);room.style.setProperty('--lx',(state!=='rest'&&x!=null&&!reduce)?x+'px':'50%');
 room.querySelectorAll('.wr-space').forEach(c=>{const me=c.dataset.space;c.classList.toggle('hl',state===me);c.classList.toggle('dim',state!=='rest'&&state!==me);
  const b=c.querySelector('.wr-btn');b.classList.toggle('primary',state===me);b.classList.toggle('secondary',state!==me)})}
room.querySelectorAll('.wr-space').forEach(c=>{const st=c.dataset.space==='private'?'private':'open';
 c.addEventListener('pointermove',e=>lantern(st,e.clientX-room.getBoundingClientRect().left));c.addEventListener('pointerleave',()=>lantern('rest'))});
lantern('rest');
"""


def render(css, tokens):
    density = {k: [tokens[f"density.row.{k}"]["value"]["value"], tokens[f"density.row.{k}"]["touch"]["value"]] for k in ("nav", "tree")}
    lantern = {s: tokens[f"effect.lantern.{s}"]["value"] for s in ("rest", "open", "private")}
    js = JS.replace("__DENSITY__", json.dumps(density)).replace("__LANTERN__", json.dumps(lantern))
    n = len(tokens)
    toc = [("Fundamentos", None), ("Cor", "cor"), ("Tipografia", "tipo"), ("Espaçamento", "espaco"), ("Raio", "raio"),
           ("Tamanhos", "tamanho"), ("Elevação", "elevacao"), ("Movimento", "movimento"), ("Densidade", "densidade"),
           ("Componentes", None), ("Todos", "componentes")]
    toc_html = "".join(f'<div class="grp">{t}</div>' if a is None else f'<a href="#{a}">{t}</a>' for t, a in toc)
    sections = [
        ("cor", "Cor", "Cada token tem claro e escuro. A faixa de cima mostra os dois; a de baixo, o tema atual.", color_section(tokens)),
        ("tipo", "Tipografia", "Inter no Figma, fonte do sistema (SF) no app, mesmas métricas.", type_section(tokens)),
        ("espaco", "Espaçamento", "Grade de 8, com 4 nos lugares apertados.", scale_section(tokens, "space", "space")),
        ("raio", "Raio", "", scale_section(tokens, "radius", "radius")),
        ("tamanho", "Tamanhos", "Controles, ícones e as larguras fixas da shell.", scale_section(tokens, "size", "size")),
        ("elevacao", "Elevação", "Duas sombras por nível: ambiente e principal.", f'<div class="elevs">{elevation_section(tokens)}</div>'),
        ("movimento", "Movimento", "", motion_section(tokens)),
        ("densidade", "Densidade", "Ponteiro no Mac; toque no iPhone e no iPad (mínimo de 44 pt da Apple).", density_section(tokens)),
        ("componentes", "Componentes", "Cópias em HTML dos componentes de WrDesign, desenhadas só com os tokens.", components_section()),
    ]
    body = "".join(f'<section class="canvas" id="{i}"><h2>{t}</h2><p class="lead">{esc(lead)}</p>{content}</section>' for i, t, lead, content in sections)
    mark = '<svg width="22" height="22" viewBox="0 0 24 24"><circle cx="6" cy="6" r="4" fill="var(--wr-color-brand-ink)"/><circle cx="18" cy="6" r="4" fill="var(--wr-color-brand-ink)"/><circle cx="6" cy="18" r="4" fill="var(--wr-color-brand-violet)"/><circle cx="18" cy="18" r="4" fill="var(--wr-color-brand-magenta)"/></svg>'
    return f"""<!doctype html>
<html lang="pt-BR"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Writeopia Design System</title>
<style>{css}{CSS}</style></head><body>
<div class="top"><h1>{mark}Writeopia Design System <span class="t-body-small ter">v4 · {n} tokens</span></h1>
<div class="seg" id="theme" data-def="auto"><button data-v="auto">Auto</button><button data-v="light">Claro</button><button data-v="dark">Escuro</button></div>
<div class="seg" id="density" data-def="pointer"><button data-v="pointer">Mac</button><button data-v="touch">Toque</button></div></div>
<div class="layout"><nav class="toc">{toc_html}</nav><main>{body}</main></div>
<script>{js}</script></body></html>"""
