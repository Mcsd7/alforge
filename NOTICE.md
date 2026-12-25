# AVISO — ALFORGE

Copyright © 2026 Marcos Dantas Leandro / Offensive Technology
(@offensivetechnology7).

O código-fonte próprio do ALFORGE (app Android, gateway local, scripts,
site e marca) é software livre: você pode redistribuí-lo e/ou modificá-lo
sob os termos da **GNU General Public License, versão 3** (GPL-3.0),
publicada pela Free Software Foundation. O texto completo está no arquivo
[`LICENSE`](LICENSE). Isso significa, em resumo: uso, estudo, modificação
e redistribuição são livres, **desde que** o crédito ao autor original seja
mantido e qualquer versão modificada distribuída continue aberta sob a
mesma licença, com o código-fonte disponível. Clone fechado lucrando sem
devolver o código não é permitido.

O ALFORGE é distribuído na esperança de ser útil, mas **sem nenhuma
garantia**; veja a GPL-3.0 para detalhes.

## Componentes de terceiros

O ALFORGE não é afiliado a nenhum dos projetos abaixo. Cada componente
mantém sua própria licença e copyright dos respectivos autores.

### Embarcados no APK

| Componente | Licença | Observação |
|---|---|---|
| proot 5.1.107.105 (+ loader) | GPL-2.0 | Programa separado, executado como subprocesso (agregação, não ligação com o código do app). Pacote oficial Termux. Aviso em `app/src/main/assets/licenses/PROOT-NOTICE.txt`. |
| libtalloc 2.6.0 | GPL-3.0 | Biblioteca usada pelo proot. Pacote oficial Termux. |
| libandroid-shmem 0.7 | ver metadados do pacote Termux | Pacote oficial Termux. |
| xterm.js + addon-fit | MIT | Textos em `app/src/main/assets/licenses/`. |
| Kotlin standard library | Apache-2.0 | Compilada no app. |

### Baixados em tempo de execução (não redistribuídos no APK)

Na primeira execução e pela Loja interna, o app baixa componentes das
fontes oficiais, com verificação de hash, para o ambiente privado do
usuário. Eles **não fazem parte do ALFORGE** e não são redistribuídos
junto com ele:

- **Debian 12 ARM64** (rootfs) e pacotes `.deb` oficiais — licenças livres
  variadas por pacote (GPL, LGPL, MIT, BSD, Apache-2.0 etc.; ver
  `/usr/share/doc/*/copyright` dentro do ambiente).
- **Node.js** — MIT.
- **Python** — PSF License. **Git** — GPL-2.0. **zsh** — licença própria
  (estilo MIT). **neofetch** — MIT. **micro** — MIT.
- Ferramentas da Loja, entre outras: **OpenJDK/Temurin** (GPL-2.0 com
  Classpath Exception), **Gradle** (Apache-2.0), **apktool** (Apache-2.0),
  **Go** (BSD-3-Clause), **PHP** (PHP License), **Ruby** (Ruby License /
  BSD-2-Clause), **GCC/G++** (GPL-3.0 com exceção de runtime),
  **aapt/zipalign/apksigner** do AOSP (Apache-2.0), **Eclipse Compiler for
  Java — ecj** (EPL), **R8/D8** (Apache-2.0) e o `android.jar` da
  plataforma Android 30 (termos do Android SDK).

### Claude Code — proprietário, fora do projeto

O **Claude Code é software proprietário da Anthropic**. Ele **não faz
parte do ALFORGE, não é código aberto e não é redistribuído** neste
projeto nem dentro do APK. Na configuração inicial, o app baixa os
pacotes oficiais do Claude Code diretamente da fonte oficial, para o
ambiente privado do próprio usuário, que o utiliza sob os termos da
Anthropic. O ALFORGE é um projeto independente, sem afiliação com a
Anthropic, Google, Groq, NVIDIA ou Inferway. Marcas e nomes citados
pertencem aos seus respectivos donos.

O uso de modelos de terceiros (Gemini, Groq, NVIDIA NIM, Inferway) por
meio do gateway local usa as chaves gratuitas do próprio usuário e está
sujeito aos termos e cotas de cada provedor, que podem mudar.
