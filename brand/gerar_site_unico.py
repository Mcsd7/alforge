#!/usr/bin/env python3
"""Gera site/alforge-site.html (arquivo unico): CSS/JS inline, logo/prints/
video embutidos em base64, sem fontes externas (fallback do sistema)."""
import base64, os, re, urllib.parse
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SITE = os.path.join(ROOT, "site")
s = open(os.path.join(SITE, "index.html")).read()
css = open(os.path.join(SITE, "assets/style.css")).read()
js = open(os.path.join(SITE, "assets/app.js")).read()
# fontes do sistema no arquivo unico
s = re.sub(r'<link rel="preconnect"[^>]*>\n', '', s)
s = re.sub(r'<link href="https://fonts\.googleapis\.com[^>]*>\n', '', s)
css = css.replace("'Archivo',", "").replace("'Inter',", "").replace("'JetBrains Mono',", "")
s = s.replace('<link rel="stylesheet" href="assets/style.css">', f"<style>\n{css}\n</style>")
s = s.replace('<script src="assets/app.js" defer></script>', f"<script>\n{js}\n</script>")
logo = open(os.path.join(SITE, "assets/alforge-logo.svg")).read().strip()
s = s.replace('src="assets/alforge-logo.svg"',
              'src="data:image/svg+xml,' + urllib.parse.quote(logo) + '"')
def b64(path, mime):
    return f"data:{mime};base64," + base64.b64encode(open(path, 'rb').read()).decode()
for name in ["agente", "manual", "loja", "arquivos"]:
    s = s.replace(f'src="assets/prints/{name}.jpg"',
                  'src="' + b64(os.path.join(SITE, f"assets/prints/{name}.jpg"), "image/jpeg") + '"')
s = s.replace('poster="assets/video-poster.jpg"',
              'poster="' + b64(os.path.join(SITE, "assets/video-poster.jpg"), "image/jpeg") + '"')
s = s.replace('src="assets/agente.mp4"',
              'src="' + b64(os.path.join(SITE, "assets/agente.mp4"), "video/mp4") + '"')
assert 'assets/' not in s and 'googleapis' not in s, "referencia externa sobrou"
out = os.path.join(SITE, "alforge-site.html")
open(out, "w").write(s)
print(out, len(s.encode()), "bytes")
