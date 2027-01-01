# ALFORGE

**IA grátis pra programar no celular.** Alforje + forja: tudo no bolso, pronto
pra construir. Produto do canal
[Offensive Technology](https://www.youtube.com/@offensivetechnology7).

Site e download: **https://mcsd7.github.io/alforge/**

O ALFORGE é um APK Android independente (sem Termux, sem Andronix, sem PC,
sem root) que monta um ambiente de programação completo dentro do próprio
celular: **Linux Debian 12 real** (proot embarcado), terminal do agente de IA,
terminal manual, loja de ferramentas, gerenciador de arquivos e IDE leve.
Foi feito e testado num celular fraco de verdade — Galaxy A07, 4 GB de RAM.

> **Versão pública atual: 2.11.3** — rolagem dentro do agente (Claude e
> Codex), conversa preservada, copiar por arrasto, Codex no app e ponte
> entre os agentes, testada no Galaxy A07 do autor. O que está lançado é sempre o
> que está nas [Releases](https://github.com/Mcsd7/alforge/releases).

## Como funciona

Na primeira execução, o app baixa das fontes oficiais — com verificação de
hash (SHA-256/SHA-512), progresso real e retomada se interromper — o rootfs
Debian 12 ARM64, o Node.js oficial, Python, Git, zsh e o Claude Code oficial,
tudo para os dados privados do próprio app. Nada disso vem dentro do APK
(que tem só ~1,2 MB) e nada é redistribuído por este projeto.

Por trás da interface do terminal roda um **gateway local** que traduz as
chamadas do agente para APIs gratuitas com a **chave do próprio usuário**.
Não há modo de IA paga embutido: só APIs grátis.

## Provedores de IA (chave gratuita do usuário)

- **Google Gemini** — cota gratuita oficial.
- **Groq** — modelos abertos (ex.: GPT-OSS) com cota gratuita.
- **NVIDIA NIM** — modelos abertos com cota gratuita.
- **Inferway** — Qwen4 35B-A3B Uncensored com cota diária gratuita
  (o Qwen3.8 é pago e vem rotulado como tal no app; nunca é usado
  automaticamente).

Configuração simples: colar a chave, escolher um modelo pronto da lista,
salvar e usar. As chaves ficam num cofre AES-GCM com chave no Android
Keystore, mascaradas na tela, nunca em logs, e são enviadas somente ao
provedor escolhido, para gerar as respostas. Cotas gratuitas são dos
provedores e podem mudar; quando um limite é atingido, o app faz rotação
entre modelos do mesmo provedor (a rotação automática nunca usa modelo
pago). O uso de modelos não-Claude por gateway não é suportado
oficialmente pela Anthropic e pode quebrar em atualizações do Claude Code.

## Segurança, sem letra miúda

- A chave fica criptografada no Android (AES-GCM + Android Keystore) e só é
  enviada ao provedor que você escolheu. O agente não recebe a chave: quem
  conversa com o provedor é um gateway local do app, em porta efêmera com
  handshake autenticado.
- **O Linux do app não é uma sandbox isolada.** Ele roda via proot com as
  permissões do próprio ALFORGE. Código executado pelo agente — ou de um
  projeto que você abrir — pode alterar arquivos do ambiente e gastar sua
  cota de API. Rode só projetos confiáveis e escolha em Configurações se o
  agente executa sem pedir ou pergunta antes de cada ação (a primeira
  utilização do modo sem pedir exige confirmação explícita).
- Downloads de componentes são de fontes oficiais com hash fixado; APKs
  compilados no app são inspecionados (nome, pacote, permissões e SHA-256)
  antes de instalar, a partir de uma cópia privada conferida por hash.

## O que tem dentro

- **🤖 Agente** — terminal real (xterm.js + PTY via JNI) com o agente de IA
  programando: cria e edita arquivos, roda comandos, testa o resultado.
- **⌨ Manual** — segundo terminal, shell Linux de verdade (zsh estilizado,
  `neofetch`, aliases, comando `ajuda`), independente do agente.
- **Arquivos** — gerenciador estilo Android sobre o `/root` do ambiente:
  navegar, buscar, pré-visualizar, abrir pasta no terminal, editar no micro.
- **Loja** — ferramentas gratuitas sob demanda (só baixa o que você quer):
  JDK 21, Gradle, apktool, Go, PHP, Ruby, GCC/G++ e utilidades, com peso
  visível e downloads oficiais verificados por hash.
- **IDE leve** — editor micro com tema próprio, `EDITOR=micro`.
- **Configurações** — provedores/modelos, versões, armazenamento,
  diagnóstico, atualizar o Claude Code, reiniciar o ambiente.
- Setup retomável com reparo dirigido: upgrades nunca rebaixam componentes
  válidos e ferramentas cosméticas nunca travam a abertura.

- **Compilador de APK dentro do app** (desde a 2.9.0) — item "Compilador
  APK" na Loja (requer o JDK 21), botão "Compilar APK" em Arquivos e
  comando `alforge-build` (aapt → ecj → d8 → zipalign → apksigner).
  Limite honesto: projetos Java 8 simples, sem Kotlin/AndroidX/Gradle.

## Instalar

1. Baixe o APK mais recente em
   [Releases](https://github.com/Mcsd7/alforge/releases) ou pelo site.
   SHA-256 do APK público 2.11.3 (`Alforge-2.11.3.apk`, 1.318.201 bytes):
   `f01a422625d761a88f00d3034f7aef422458c5d82f88b61d85dc99daf8fff937`
2. Instale permitindo "instalar apps desconhecidos" para o app usado no
   download. Requisitos: Android 8+ (API 26), processador ARM64.
3. Garanta ~2,5 GB livres (o ambiente instalado ocupa ~1 GB; mais conforme as
   ferramentas da Loja) e Wi-Fi na primeira execução: o Setup baixa e
   instala tudo sozinho, com progresso real.
4. Em Configurações → Provedores, cole uma chave gratuita (Gemini, Groq,
   NVIDIA NIM ou Inferway), escolha o modelo e toque em "Salvar e usar".
5. Projetos ficam em `/root/workspace` dentro do ambiente.

## Arquitetura

Kotlin com Android Views (sem Compose, pra ficar leve), `minSdk 26`,
`targetSdk 28` (permite executar os binários do rootfs nos dados do app;
distribuição por sideload, fora da Play Store), só `arm64-v8a`.
proot 5.1.107.105 + loader + libtalloc + libandroid-shmem (pacotes oficiais
Termux, bionic) embarcados em `app/src/main/assets/proot/`, extraídos para
os dados privados. Terminal: xterm.js em WebView + PTY real em C
(`native/pty.c` → `libpty.so`). Gateway local em Node sem dependências
(`app/src/main/assets/gateway/gateway.js`), só em `127.0.0.1`, com token
por sessão; detalhes em `app/docs/API_GATEWAY.md`.

Componentes baixados em tempo de execução, sempre de fontes oficiais com
hash fixado: Debian 12 ARM64 (images.linuxcontainers.org), Node.js
v26.15.1, Python 3.12.16, Git 2.39.5, zsh 5.9, Claude Code
`@anthropic-ai/claude-code@2.1.357` e as ferramentas da Loja.

## Compilar a partir do código-fonte

Sem Gradle/AGP: pipeline manual reproduzível em `./build.sh`
(aapt2 + kotlinc + d8 + zipalign + apksigner). Requer JDK 17 e Android SDK
(build-tools + platform) acessíveis ao script; veja os caminhos no topo do
`build.sh`. A assinatura usa um keystore fora do repositório
(`~/workspace/tools/`): se não existir, o script gera um de debug/release
local — **nenhuma chave de assinatura faz parte deste projeto**, então um
APK compilado por você não instala por cima do oficial (assinatura
diferente), o que é o comportamento esperado.

Testes: `./tests/run-tests.sh` (JVM) e `tests/gateway/run.sh` (gateway).

## Limitações conhecidas

- Distribuição por sideload (targetSdk 28); não publicável na Play Store.
- Ambiente instalado ocupa ~1 GB+; o agente é pesado para 4 GB de RAM —
  funciona no A07, mas tarefas muito grandes podem ficar lentas.
- Cotas gratuitas dos provedores são limitadas e podem mudar sem aviso.
- URLs de componentes são fixadas por versão: se uma fonte oficial rotacionar
  a versão, uma instalação nova pode precisar de atualização do app.
- O compilador de APK cobre Java 8 simples (sem Kotlin/AndroidX/Gradle).

## Licença

**Código aberto — GPL-3.0.** Copyright © 2026 Marcos Dantas Leandro /
Offensive Technology. Você pode usar, estudar, modificar e redistribuir o
ALFORGE, desde que mantenha o crédito ao autor original e que qualquer
versão modificada distribuída continue aberta sob a mesma licença, com o
código-fonte disponível. Texto completo em [`LICENSE`](LICENSE);
componentes de terceiros e avisos em [`NOTICE.md`](NOTICE.md).

O Claude Code é software proprietário da Anthropic: não faz parte deste
projeto, não é redistribuído no APK e é baixado pelo próprio usuário, da
fonte oficial, na configuração inicial. Projeto independente, sem
afiliação com Anthropic, Google, Groq, NVIDIA ou Inferway.
