#!/usr/bin/env python3
"""ALFORGE — icone, logo e prints renderizados a partir da UI real do codigo.

Sem KVM/emulador nesta VM: os prints sao RENDERIZACOES fieis (cores, textos e
estrutura do MainActivity.kt), nao capturas de aparelho. Rotulado no site/docs.
"""
import math, os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app/src/main/res")
SITE = os.path.join(ROOT, "site/assets")
BRAND = os.path.join(ROOT, "brand")
FD = "/usr/share/fonts/truetype/dejavu/"
def font(name, size): return ImageFont.truetype(FD + name, size)
FB = lambda s: font("DejaVuSans-Bold.ttf", s)
FR = lambda s: font("DejaVuSans.ttf", s)
MB = lambda s: font("DejaVuSansMono-Bold.ttf", s)
MR = lambda s: font("DejaVuSansMono.ttf", s)

ORANGE = (255, 122, 0); ORANGE_D = (184, 77, 0); CREAM = (255, 225, 194)
SPARK = (255, 179, 71); INK = (16, 16, 18); BG = (11, 11, 12)

# ---------------- icone: alforje (bolsa+alca+fivela) + fagulhas da forja ----
def draw_icon(size, background=True, round_mask=False):
    SS = 4; S = size * SS
    img = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    d = ImageDraw.Draw(img)
    u = S / 108.0
    def P(x, y): return (x * u, y * u)
    if background:
        d.rectangle([0, 0, S, S], fill=BG + (255,))
        # grade tecnica sutil
        for g in range(0, 109, 18):
            d.line([P(g, 0), P(g, 108)], fill=(26, 26, 29, 255), width=max(1, int(u)))
            d.line([P(0, g), P(108, g)], fill=(26, 26, 29, 255), width=max(1, int(u)))
    # fagulhas
    for cx, cy, r in [(83, 30, 4.2), (25, 27, 3.2), (75, 19, 2.4)]:
        d.polygon([P(cx, cy - r), P(cx + r * .62, cy), P(cx, cy + r), P(cx - r * .62, cy)], fill=SPARK + (255,))
    # alca do alforje
    d.arc([P(39, 24), P(69, 52)], start=180, end=360, fill=ORANGE + (255,), width=int(5 * u))
    # corpo da bolsa (trapezio, cantos inferiores arredondados)
    d.polygon([P(32, 42), P(76, 42), P(80, 72), P(28, 72)], fill=ORANGE + (255,))
    d.rounded_rectangle([P(28, 62), P(80, 86)], radius=10 * u, fill=ORANGE + (255,))
    # aba
    d.polygon([P(32, 42), P(76, 42), P(73.5, 54), P(54, 63), P(34.5, 54)], fill=ORANGE_D + (255,))
    for rx in (38, 70): d.ellipse([P(rx-1.8, 46.2), P(rx+1.8, 49.8)], fill=CREAM + (255,))
    # correia central + fivela
    d.rectangle([P(49, 42), P(59, 78)], fill=INK + (255,))
    d.rounded_rectangle([P(44, 62), P(64, 76)], radius=3 * u, outline=CREAM + (255,), width=int(4 * u))
    d.rectangle([P(51.5, 66), P(56.5, 72)], fill=CREAM + (255,))
    d.rectangle([P(34, 82), P(74, 86)], fill=INK + (255,))
    img = img.resize((size, size), Image.LANCZOS)
    if round_mask:
        mask = Image.new("L", (size * 4, size * 4), 0)
        ImageDraw.Draw(mask).ellipse([0, 0, size * 4, size * 4], fill=255)
        img.putalpha(mask.resize((size, size), Image.LANCZOS))
    return img

LOGO_SVG = """<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 108 108" role="img" aria-label="ALFORGE">
<rect width="108" height="108" fill="#0b0b0c"/>
<path d="M83 25.8 85.6 30 83 34.2 80.4 30Z" fill="#ffb347"/>
<path d="M25 23.8 27 27 25 30.2 23 27Z" fill="#ffb347"/>
<path d="M75 16.6 76.5 19 75 21.4 73.5 19Z" fill="#ffb347"/>
<path d="M39 42a15 14 0 0 1 30 0" fill="none" stroke="#ff7a00" stroke-width="5"/>
<path d="M32 42h44l4 30a14 14 0 0 1-14 14H42a14 14 0 0 1-14-14Z" fill="#ff7a00"/>
<path d="M32 42h44l-2.5 12L54 63 34.5 54Z" fill="#b84d00"/><circle cx="38" cy="48" r="1.8" fill="#ffe1c2"/><circle cx="70" cy="48" r="1.8" fill="#ffe1c2"/>
<rect x="49" y="42" width="10" height="36" fill="#101012"/>
<rect x="44" y="62" width="20" height="14" rx="3" fill="none" stroke="#ffe1c2" stroke-width="4"/>
<rect x="51.5" y="66" width="5" height="6" fill="#ffe1c2"/><rect x="34" y="82" width="40" height="4" fill="#101012"/>
</svg>
"""

def save_icons():
    os.makedirs(BRAND, exist_ok=True)
    with open(os.path.join(BRAND, "alforge-logo.svg"), "w") as f: f.write(LOGO_SVG)
    with open(os.path.join(SITE, "alforge-logo.svg"), "w") as f: f.write(LOGO_SVG)
    draw_icon(512).save(os.path.join(BRAND, "alforge-icon-512.png"))
    draw_icon(512).save(os.path.join(SITE, "alforge-icon-512.png"))
    for name, px in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)]:
        d = os.path.join(RES, f"mipmap-{name}"); os.makedirs(d, exist_ok=True)
        draw_icon(px).save(os.path.join(d, "ic_launcher.png"))
        draw_icon(px, round_mask=True).save(os.path.join(d, "ic_launcher_round.png"))

# ---------------- prints renderizados da UI real ---------------------------
W, H = 720, 1560
C = dict(bg=(7,7,8), card=(18,18,20), border=(52,52,56), orange=ORANGE,
         green=(145,212,157), text=(242,242,244), gray=(160,160,166),
         dim=(120,120,126), term=(232,232,235), amber=(255,196,150))

def rr(d, box, r, **kw): d.rounded_rectangle(box, radius=r, **kw)
def txt(d, xy, s, f, fill, anchor="la"): d.text(xy, s, font=f, fill=fill, anchor=anchor)

def term_header(d, active="agent", status="● GROQ gpt-oss-120b"):
    d.rectangle([0, 0, W, H], fill=C["bg"])
    rr(d, [16, 14, W-16, 104], 28, fill=C["card"], outline=(48,48,52), width=2)
    txt(d, (40, 59), "ALFORGE", FB(36), C["orange"], "lm")
    rr(d, [252, 36, 560, 82], 23, fill=(20,34,24), outline=(42,84,54), width=2)
    txt(d, (406, 59), status, FB(23), C["green"], "mm")
    for x in (584, 648):
        rr(d, [x, 28, x+56, 90], 16, fill=(30,30,32), outline=(58,58,62), width=2)
    # pasta / carrinho simples
    d.polygon([(596,52),(612,52),(618,60),(628,60),(628,76),(596,76)], fill=(255,176,32))
    d.line([(660,44),(666,44),(672,68),(692,68)], fill=C["text"], width=4)
    d.ellipse([670,72,678,80], fill=C["text"]); d.ellipse([686,72,694,80], fill=C["text"])
    rr(d, [16, 118, W-16, 190], 28, fill=(16,16,18), outline=(44,44,48), width=2)
    for i, (label, kind) in enumerate([("Agente","agent"),("Manual","manual")]):
        x0 = 24 + i * (W//2 - 16)
        if kind == active:
            rr(d, [x0, 126, x0 + W//2 - 40, 182], 20, fill=C["orange"])
            txt(d, (x0 + (W//2-40)//2, 154), label, FB(29), (24,12,0), "mm")
        else:
            txt(d, (x0 + (W//2-40)//2, 154), label, FR(29), (190,190,195), "mm")

def term_footer(d, shortcuts):
    y = H - 210
    d.rectangle([0, y, W, y+96], fill=(14,14,15))
    d.line([0, y, W, y], fill=(48,48,48), width=2)
    x = 18
    for s in shortcuts:
        w = d.textlength(s, font=FR(25)) + 44
        if x + w > W - 8: break
        rr(d, [x, y+20, x+w, y+76], 28, fill=(30,26,22), outline=(96,64,38), width=2)
        txt(d, (x+w/2, y+48), s, FR(25), C["amber"], "mm"); x += w + 14
    y2 = H - 104
    d.rectangle([0, y2, W, H], fill=(17,18,19))
    d.line([0, y2, W, y2], fill=(48,48,48), width=2)
    x = 18
    for s in ["ESC","TAB","CTRL","^C","^D","←","↑","↓","→"]:
        w = max(72, d.textlength(s, font=FR(24)) + 36)
        if x + w > W - 8: break
        rr(d, [x, y2+20, x+w, y2+84], 18, fill=(28,29,31), outline=(66,66,70), width=2)
        txt(d, (x+w/2, y2+52), s, FR(24), (238,238,240), "mm"); x += w + 12

def lines(d, items, x=36, y=228, lh=46, size=27):
    for s, col, bold in items:
        txt(d, (x, y), s, MB(size) if bold else MR(size), col); y += lh
    return y

AGENT_SHORT = ["Continuar","Corrigir erro","Executar","Testar","Explicar"]
MANUAL_SHORT = ["neofetch","IDE micro","^S","Sair ^Q","ls","tree"]

def screen_agent(stage=99, typed=""):
    img = Image.new("RGB", (W, H), C["bg"]); d = ImageDraw.Draw(img)
    term_header(d, "agent")
    rr(d, [36, 232, 560, 372], 18, outline=C["orange"], width=3)
    txt(d, (64, 262), "✻ Welcome to Claude Code!", MB(28), C["text"])
    txt(d, (64, 322), "v2.1.357 · ~/workspace", MR(25), C["gray"])
    y = 420
    prompt = "cria um jogo da cobrinha em python"
    shown = typed if stage < 1 else prompt
    # quebra o prompt em 2 linhas como no terminal
    cut = shown.rfind(" ", 0, 30) if len(shown) > 30 else len(shown)
    txt(d, (36, y), "❯ " + shown[:cut], MR(27), C["text"]); y += 46
    if len(shown) > 30:
        txt(d, (36, y), "  " + shown[cut+1:], MR(27), C["text"]); y += 46
    if stage >= 2:
        y += 18
        y = lines(d, [
            ("● Write(cobrinha.py)", C["green"], False),
            ("  84 linhas criadas", C["gray"], False),
        ], y=y)
    if stage >= 3:
        y = lines(d, [
            ("● Bash(python3 cobrinha.py)", C["green"], False),
            ("  Jogo rodando. Use as setas!", C["gray"], False),
            ("", C["text"], False),
            ("Pronto. Jogo criado e executado", C["text"], True),
            ("sem sair do celular.", C["gray"], False),
        ], y=y)
    if stage >= 4:
        txt(d, (36, y + 28), "❯ ", MR(27), C["orange"])
        d.rectangle([78, y+30, 94, y+58], fill=C["orange"])
    term_footer(d, AGENT_SHORT)
    return img

def screen_manual():
    img = Image.new("RGB", (W, H), C["bg"]); d = ImageDraw.Draw(img)
    term_header(d, "manual", status="● MANUAL · zsh")
    y = lines(d, [
        ("ALFORGE terminal manual (zsh)", C["orange"], True),
        ("Digite ajuda para ver os atalhos.", C["gray"], False),
        ("", C["text"], False),
    ], y=232)
    txt(d, (36, y), "alforge ", MB(27), C["orange"])
    txt(d, (36 + d.textlength("alforge ", font=MB(27)), y), "~/workspace ", MR(27), (157,180,200))
    txt(d, (36 + d.textlength("alforge ~/workspace ", font=MR(27)), y), "❯ neofetch", MR(27), C["text"])
    y += 64
    logo = ["        _,met$$$$$gg.", "     ,g$$$$$$$$$$$$$$$P.",
            "   ,g$$P\"\"       \"\"\"Y$$.\".", "  ,$$P'              `$$$".replace("`","'"),
            " ',$$P       ,ggs.     `$$b:", " `d$$'     ,$P\"'   .    $$$",
            "  $$P      d$'     ,    $$P", "  $$:      $$.   -    ,d$$'",
            "  $$;      Y$b._   _,d$P'", "  Y$$.    `.`\"Y$$$$P\"'",
            "  `$$b      \"-.__", "   `Y$$", "    `Y$$.", "      `$$b.",
            "        `Y$$b.", "           `\"Y$b._", "               `\"\"\"\""]
    specs = [("alforge@debian", C["orange"], True), ("--------------", C["gray"], False),
             ("OS: Debian 12 aarch64", C["text"], False),
             ("Host: ALFORGE (proot)", C["text"], False),
             ("Shell: zsh 5.9", C["text"], False),
             ("Terminal: ALFORGE", C["text"], False),
             ("CPU: ARM64", C["text"], False),
             ("Memory: 4 GB (Galaxy A07)", C["text"], False)]
    for i, l in enumerate(logo):
        txt(d, (26, y + i*32), l, MR(18), (215, 60, 80))
    for i, (s, col, b) in enumerate(specs):
        txt(d, (336, y + 6 + i*40), s, MB(21) if b else MR(21), col)
    y2 = y + len(logo)*32 + 36
    txt(d, (36, y2), "alforge ", MB(27), C["orange"])
    txt(d, (36 + d.textlength("alforge ", font=MB(27)), y2), "~/workspace ", MR(27), (157,180,200))
    txt(d, (36 + d.textlength("alforge ~/workspace ", font=MR(27)), y2), "❯ ", MR(27), C["text"])
    d.rectangle([36 + d.textlength("alforge ~/workspace ❯ ", font=MR(27)), y2+2,
                 52 + d.textlength("alforge ~/workspace ❯ ", font=MR(27)), y2+30], fill=C["orange"])
    term_footer(d, MANUAL_SHORT)
    return img

def page_header(d, title, subtitle, active):
    d.rectangle([0, 0, W, H], fill=(5,5,5))
    d.rectangle([32, 34, 42, 94], fill=C["orange"])
    txt(d, (62, 40), title, FB(42), (255,255,255))
    txt(d, (62, 96), subtitle, FR(24), C["gray"])
    nav = ["Terminal","Arquivos","Loja","API","Config","Setup"]
    x = 32; y = 150
    for n in nav:
        w = d.textlength(n, font=FR(25)) + 44
        if n == active:
            rr(d, [x, y, x+w, y+58], 29, fill=C["orange"])
            txt(d, (x+w/2, y+29), n, FB(25), (24,12,0), "mm")
        else:
            rr(d, [x, y, x+w, y+58], 29, fill=(26,26,28), outline=(58,58,62), width=2)
            txt(d, (x+w/2, y+29), n, FR(25), (225,225,228), "mm")
        x += w + 12
        if x > W - 140 and n != nav[-1]:
            x = 32; y += 72
    return y + 92

def screen_store():
    img = Image.new("RGB", (W, H), (5,5,5)); d = ImageDraw.Draw(img)
    y = page_header(d, "Loja de ferramentas", "Grátis • download oficial verificado", "Loja")
    rr(d, [32, y, W-32, y+76], 20, fill=(22,22,24), outline=(72,72,78), width=2)
    txt(d, (58, y+38), "Buscar ferramenta…", FR(27), (138,138,144), "lm"); y += 112
    tools = [("Linguagens", [("JDK 21","Java para Android e Gradle","206 MB","Não instalado"),
                             ("Go 1.27","Binários rápidos, direto do celular","67 MB","Não instalado")]),
             ("Build e APK", [("Gradle 8.14","Build de projetos e APKs · pede o JDK","137 MB","Não instalado"),
                              ("apktool 2.12","Desmontar e remontar APK · pede o JDK","26 MB","Não instalado")]),
             ("Núcleo", [("Python · Git · zsh","Já vem instalado no ambiente","—","✓ Já vem no app")])]
    for cat, items in tools:
        txt(d, (36, y+16), f"{cat}  •  {len(items)}", FB(29), (255,154,54)); y += 58
        for name, desc, size, state in items:
            rr(d, [32, y, W-32, y+168], 28, fill=C["card"], outline=C["border"], width=2)
            txt(d, (58, y+22), name, FB(31), (255,255,255))
            if size != "—":
                w = d.textlength(size, font=FR(22)) + 36
                rr(d, [W-58-w, y+20, W-58, y+62], 21, fill=(36,26,18), outline=(96,64,38), width=2)
                txt(d, (W-58-w/2, y+41), size, FR(22), C["amber"], "mm")
            txt(d, (58, y+70), desc, FR(24), (190,190,196))
            ok = state.startswith("✓")
            txt(d, (58, y+112), state, FB(23), C["green"] if ok else (150,150,156))
            if not ok:
                rr(d, [W-238, y+98, W-58, y+150], 18, fill=C["orange"])
                txt(d, (W-148, y+124), "Instalar", FB(25), (24,12,0), "mm")
            y += 188
        y += 18
    return img

def screen_files():
    img = Image.new("RGB", (W, H), (5,5,5)); d = ImageDraw.Draw(img)
    y = page_header(d, "Arquivos", "Pastas do Linux do app • toque abre", "Arquivos")
    for i, (label, act) in enumerate([("⌂ root", False), ("workspace", True)]):
        x = 32 + i * 210
        w = d.textlength(label, font=FR(25)) + 48
        if act:
            rr(d, [x, y, x+w, y+58], 29, fill=C["orange"]); txt(d, (x+w/2, y+29), label, FB(25), (24,12,0), "mm")
        else:
            rr(d, [x, y, x+w, y+58], 29, fill=(26,26,28), outline=(58,58,62), width=2)
            txt(d, (x+w/2, y+29), label, FR(25), (225,225,228), "mm")
        if i == 0: txt(d, (x+w+16, y+29), "›", FR(30), (130,130,136), "mm")
    y += 92
    rr(d, [32, y, W-32, y+76], 20, fill=(22,22,24), outline=(72,72,78), width=2)
    txt(d, (58, y+38), "Buscar nesta pasta…", FR(27), (138,138,144), "lm"); y += 104
    txt(d, (36, y), "Espaço do ambiente: 1,2 GB usados", FR(24), (150,150,156)); y += 40
    rr(d, [32, y, W-32, y+14], 7, fill=(44,44,48))
    rr(d, [32, y, 32 + (W-64)*0.34, y+14], 7, fill=C["orange"]); y += 52
    entries = [("projetos", "Pasta • hoje", "dir"), ("cobrinha.py", "2,4 KB • hoje", "py"),
              ("tarefas.py", "3,1 KB • hoje", "py"), ("app.js", "8,1 KB • ontem", "js"),
              ("meu-app.apk", "1,1 MB • ontem", "apk"), ("README.md", "1,8 KB • ontem", "md")]
    for name, meta, kind in entries:
        rr(d, [32, y, W-32, y+116], 26, fill=C["card"], outline=C["border"], width=2)
        if kind == "dir":
            d.polygon([(58,y+44),(86,y+44),(94,y+54),(116,y+54),(116,y+82),(58,y+82)], fill=(255,176,32))
        else:
            col = {"py": C["green"], "js": (255,213,79), "apk": C["orange"], "md": C["gray"]}[kind]
            rr(d, [62, y+34, 112, y+84], 10, outline=col, width=3)
            txt(d, (87, y+59), kind.upper()[:3], MB(19), col, "mm")
        txt(d, (140, y+24), name, FB(30), (255,255,255))
        txt(d, (140, y+66), meta, FR(24), (150,150,156))
        if kind == "dir": txt(d, (W-66, y+58), "›", FR(44), (255,154,54), "mm")
        y += 134
    return img

def save_prints():
    out = os.path.join(SITE, "prints"); os.makedirs(out, exist_ok=True)
    os.makedirs(os.path.join(BRAND, "prints"), exist_ok=True)
    screens = {"agente": screen_agent(4), "manual": screen_manual(),
               "loja": screen_store(), "arquivos": screen_files()}
    for name, img in screens.items():
        img.save(os.path.join(BRAND, "prints", name + ".png"), optimize=True)
        img.resize((480, 1040), Image.LANCZOS).save(
            os.path.join(out, name + ".jpg"), quality=74, optimize=True)
    screens["agente"].resize((480, 1040), Image.LANCZOS).save(
        os.path.join(SITE, "video-poster.jpg"), quality=74, optimize=True)

def save_video_frames(dirpath):
    os.makedirs(dirpath, exist_ok=True)
    prompt = "cria um jogo da cobrinha em python"
    frames = []
    frames += [screen_agent(0, "")] * 6
    for i in range(2, len(prompt) + 1, 2):
        frames.append(screen_agent(0, prompt[:i]))
    frames += [screen_agent(1)] * 8
    frames += [screen_agent(2)] * 10
    frames += [screen_agent(3)] * 12
    frames += [screen_agent(4)] * 18
    for i, f in enumerate(frames):
        f.resize((540, 1170), Image.LANCZOS).save(os.path.join(dirpath, f"f{i:03d}.png"))
    return len(frames)

if __name__ == "__main__":
    save_icons(); save_prints()
    n = save_video_frames("/tmp/alforge-frames")
    print(f"icone+prints ok; frames={n}")
