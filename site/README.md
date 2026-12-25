# Site de lançamento — ALFORGE

Site estático (HTML/CSS/JS puro, sem build) pronto para publicar.

## Estrutura

```
site/
├── index.html        página única (hero c/ vídeo, como funciona, terminais, telas, loja, provedores, download, FAQ)
├── assets/
│   ├── style.css     identidade ALFORGE (preto/laranja OFFTEC) — Industrial Premium / Swiss Editorial (grafite, laranja controlado)
│   ├── app.js        revelar ao rolar + vídeo do hero (reduced-motion pausa)
│   ├── alforge-logo.svg / alforge-icon-512.png   marca ALFORGE (alforje + fagulhas)
│   ├── agente.mp4 + video-poster.jpg             demonstração da interface (renderização)
│   └── prints/       telas renderizadas da UI real (agente/manual/loja/arquivos)
├── alforge-site.html  arquivo único (tudo embutido, ~395 KB) p/ abrir direto no celular
└── README.md
```

## Checklist de release (obrigatório a cada versão)

O botão de download aponta para a tag FIXA da versão publicada
(`releases/download/vX.Y.Z/Alforge-X.Y.Z.apk`), nunca para `releases/latest/...`
(com nome de arquivo da versão antiga, o link quebra quando o latest muda).
Ao publicar uma versão nova, atualizar JUNTOS, no mesmo commit:

1. `href` do botão `data-download` em `index.html` (tag + nome do APK novos);
2. versão exibida (requisitos, card de download e rodapé);
3. SHA-256 do APK novo na nota de download e no `README.md` da raiz;
4. regenerar o arquivo único: `python3 brand/gerar_site_unico.py`;
5. conferir que o link baixa o APK certo antes de anunciar.

## Como publicar no GitHub Pages

1. Criar um repositório público (ex.: `alforge-site`) — ou usar a pasta
   `docs/` do repositório do app, copiando o conteúdo de `site/` para lá.
2. Subir `index.html` + pasta `assets/` na raiz (ou em `docs/`).
3. No GitHub: **Settings → Pages → Source: Deploy from a branch → main / (root ou /docs)**.
4. Em ~1 minuto o site fica em `https://mcsd7.github.io/<repo>/`.

Alternativas igualmente simples: Netlify Drop, Vercel ou Cloudflare Pages — arrastar a
pasta `site/` e pronto. Nenhuma configuração de build é necessária.

## Testar localmente

```bash
cd site && python3 -m http.server 8000
# abrir http://localhost:8000
```

## Notas de conteúdo (honestidade)

- Qwen4 35B Uncensored (Inferway) = cota gratuita diária; Qwen3.8 = pago, rotulado.
- Cotas gratuitas são dos provedores e podem mudar — o site diz isso.
- O gateway para modelos não-Claude não é suportado oficialmente pela Anthropic — está no FAQ.
- Projeto independente, sem afiliação — está no rodapé.
- Prints/vídeo são renderizações fiéis da interface (sem emulador na VM), rotulados no site — não captura de aparelho. Regenerar: `python3 brand/gerar_marca_e_prints.py` + ffmpeg + `python3 brand/gerar_site_unico.py` (na raiz do projeto).
