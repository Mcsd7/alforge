#!/bin/sh
# alforge-build — compila um projeto Android simples em APK assinado, 100% no celular.
# Uso: alforge-build [pasta-do-projeto]   (padrao: pasta atual)
# Projeto: AndroidManifest.xml + src/**/*.java (+ res/, assets/, libs/*.jar opcionais)
# Saida:   <projeto>/build/<nome-da-pasta>.apk
#
# Projeto NAO confiavel (baixado de terceiros) e tratado como hostil:
# - symlink em qualquer ponto de src/, res/, assets/, libs/, build/ ou no
#   AndroidManifest.xml e recusado (nada de fora do projeto entra no APK);
# - nome de arquivo com caractere de controle, comecando com '@' ou com
#   aspas/barra invertida e recusado (injecao nos argfiles do ecj/d8);
# - intermediarios vao p/ staging limpo imprevisivel (mktemp) dentro do
#   projeto; build/ so recebe o APK final pronto (mv nao segue symlink);
# - pacote e permissoes do manifesto sao mostrados antes de compilar.
# Assinatura: chave de DEBUG local (~/.alforge/debug.keystore, senha padrao
# conhecida "android"). Serve p/ testar no seu celular; NAO publique assim
# em loja — p/ publicar, gere sua propria chave e assine com ela.
set -u
export TZ="${TZ:-UTC}"
PROJ_ARG="${1:-.}"
cd "$PROJ_ARG" 2>/dev/null || { echo "ERRO: pasta do projeto nao encontrada: $PROJ_ARG"; exit 1; }
PROJ="$(pwd -P)"
NAME="$(basename "$PROJ" | tr -cd 'A-Za-z0-9._-')"
[ -n "$NAME" ] || NAME="app"
ANDROID_JAR=/usr/local/alforge-apk/android.jar
R8_JAR=/usr/local/alforge-apk/r8.jar
JAVA=/usr/local/jdk/bin/java
KEYTOOL=/usr/local/jdk/bin/keytool
# JVM leve p/ celular fraco: GC serial + sem JIT tiered (startup rapido, pouca RAM)
JVM="-XX:+UseSerialGC -XX:TieredStopAtLevel=1"
# Bytes de controle (inclui quebra de linha, tab e DEL): proibidos em nomes
# de arquivo e no caminho do projeto (quebrariam/injetariam nos argfiles).
CTRL_CLASS=$(printf '\001-\037\177')
erro() { echo "ERRO: $1"; exit "${2:-1}"; }
# Nome hostil impresso no log sem os bytes de controle (nao forja linha de log)
seguro() { printf '%s' "$1" | tr '\001-\037\177' '?'; }
case "$PROJ" in
  *[$CTRL_CLASS]*) erro "o caminho do projeto tem caractere de controle: '$(seguro "$PROJ")'. Renomeie a pasta e compile de novo." ;;
esac

# --- Validacao do projeto (antes de compilar e antes de apagar qualquer coisa)
[ -L AndroidManifest.xml ] && erro "'AndroidManifest.xml' e um link simbolico. Apague o link, coloque o arquivo de verdade no projeto e compile de novo."
if [ ! -f AndroidManifest.xml ]; then
  echo "ERRO: AndroidManifest.xml nao encontrado (ou nao e arquivo comum) em $PROJ"
  echo "Modelo pronto: cp -r /usr/local/share/alforge/template ~/workspace/meu-app"
  exit 1
fi
ROOTS="src"
for d in src res assets libs build; do
  if [ -L "$d" ]; then erro "'$d' e um link simbolico. Apague o link e compile de novo (a compilacao nao segue links p/ fora do projeto)."; fi
  if [ -e "$d" ]; then
    [ -d "$d" ] || erro "'$d' existe mas nao e uma pasta. Renomeie ou apague e compile de novo."
    [ "$d" = src ] || ROOTS="$ROOTS $d"
  fi
done
if [ ! -d src ]; then
  echo "ERRO: pasta src/ nao encontrada em $PROJ (o codigo Java fica em src/**/*.java)"
  echo "Modelo pronto: cp -r /usr/local/share/alforge/template ~/workspace/meu-app"
  exit 1
fi
# Varredura da arvore usada na compilacao. Controle primeiro: depois dele,
# todo nome impresso nas recusas seguintes e seguro p/ o log.
# -exec printf + -quit: o nome pode conter a quebra de linha que estamos
# recusando, entao -print | head cortaria o nome no meio da mensagem.
# shellcheck disable=SC2086
BAD=$(find $ROOTS -name "*[$CTRL_CLASS]*" -exec printf '%s' {} \; -quit)
[ -n "$BAD" ] && erro "nome com caractere de controle (quebra de linha/tab) recusado: '$(seguro "$BAD")'. Renomeie o arquivo/pasta e compile de novo."
# shellcheck disable=SC2086
LINK=$(find $ROOTS -type l -print | head -n 1)
[ -n "$LINK" ] && erro "link simbolico recusado: '$LINK'. Links nao entram na compilacao (empacotariam arquivo de fora do projeto no APK). Copie o arquivo de verdade p/ dentro do projeto ou apague o link."
# shellcheck disable=SC2086
IRREG=$(find $ROOTS ! -type d ! -type f -print | head -n 1)
[ -n "$IRREG" ] && erro "arquivo especial recusado: '$IRREG' (nao e arquivo comum nem pasta). Apague e compile de novo."
# '@nome' viraria '@arquivo' (argfile) p/ ecj/d8; aspas e barra invertida
# quebram o argfile do ecj. Nome com espaco ou '-' continua aceito: os
# caminhos vao prefixados (src/, libs/) e entre aspas no argfile do ecj.
# shellcheck disable=SC2086
AT=$(find $ROOTS -name '@*' -print | head -n 1)
[ -n "$AT" ] && erro "nome comecando com '@' recusado: '$AT' (seria lido como argfile pelo compilador). Renomeie e compile de novo."
# shellcheck disable=SC2086
QB=$(find $ROOTS \( -name '*"*' -o -name '*\\*' \) -print | head -n 1)
[ -n "$QB" ] && erro "nome com aspas ou barra invertida recusado: '$QB'. Renomeie e compile de novo."
if [ -d libs ]; then
  # ':' num .jar quebraria o classpath (separador de caminhos do ecj)
  COLON=$(find libs -maxdepth 1 -name '*:*.jar' -print | head -n 1)
  [ -n "$COLON" ] && erro "nome de .jar com ':' recusado: '$COLON' (quebraria o classpath). Renomeie e compile de novo."
fi

# --- Manifesto: package obrigatorio + resumo p/ o usuario conferir antes.
# Achata quebras de linha p/ tag/atributo quebrado em varias linhas nao
# escapar do resumo (o aapt continua sendo a validacao de verdade).
MANIFEST_FLAT=$(tr '\n\r\t' '   ' < AndroidManifest.xml)
PKG=$(printf '%s' "$MANIFEST_FLAT" | grep -o '<manifest[^>]*>' | head -n 1 | sed -n 's/.*[[:space:]]package[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p')
[ -n "$PKG" ] || PKG=$(printf '%s' "$MANIFEST_FLAT" | grep -o '<manifest[^>]*>' | head -n 1 | sed -n "s/.*[[:space:]]package[[:space:]]*=[[:space:]]*'\([^']*\)'.*/\1/p")
[ -n "$PKG" ] || erro "AndroidManifest.xml sem package=\"...\" no elemento <manifest>. Corrija o manifesto e compile de novo."
case "$PKG" in
  *[!A-Za-z0-9_.]*|.*|*.|*..*) erro "package invalido no AndroidManifest.xml: '$(seguro "$PKG")'. Use algo como com.exemplo.meuapp." ;;
  *.*) : ;;
  *) erro "package sem ponto no AndroidManifest.xml: '$(seguro "$PKG")'. Use algo como com.exemplo.meuapp." ;;
esac
PERMS_RAW=$(printf '%s' "$MANIFEST_FLAT" | grep -o '<uses-permission[^>]*>' | sed -n 's/.*android:name[[:space:]]*=[[:space:]]*"\([^"]*\)".*/\1/p; s/.*android:name[[:space:]]*=[[:space:]]*'"'"'\([^'"'"']*\)'"'"'.*/\1/p')
PERMS_STR=$(printf '%s\n' "$PERMS_RAW" | tr -c 'A-Za-z0-9_.\n-' '?' | sort -u | tr '\n' ',' | sed 's/^,//; s/,$//; s/,/, /g')
[ -n "$PERMS_STR" ] || PERMS_STR="nenhuma"
echo "Projeto: $PROJ"
echo "Pacote: $PKG"
echo "Permissoes: $PERMS_STR"
echo "AVISO: o APK sera assinado com chave de DEBUG local (senha padrao conhecida). Otimo p/ testar no seu celular; NAO publique assim em loja."

# --- Ferramentas
falta=""
[ -x /usr/bin/aapt ] || falta="$falta aapt"
[ -x /usr/bin/zipalign ] || falta="$falta zipalign"
[ -f "$ANDROID_JAR" ] || falta="$falta android.jar"
[ -f "$R8_JAR" ] || falta="$falta d8"
[ -f /usr/share/java/ecj.jar ] || falta="$falta ecj"
[ -f /usr/share/java/apksigner.jar ] || falta="$falta apksigner"
if [ -n "$falta" ]; then
  echo "ERRO: Compilador APK nao instalado (faltando:$falta)."
  echo "Abra a aba LOJA do ALFORGE e instale 'Compilador APK' (precisa do JDK 21)."
  exit 2
fi
[ -x "$JAVA" ] || { echo "ERRO: JDK nao instalado. Abra a aba LOJA e instale 'JDK 21 (Java)'."; exit 2; }

# --- Staging limpo e imprevisivel dentro do projeto: nenhum intermediario
# mora em build/ (nada de rm -rf em arvore controlada pelo projeto, sem
# TOCTOU) e nada velho vaza p/ este build. Removido ao sair, de qualquer jeito.
STAGE=$(mktemp -d "$PROJ/.alforge-build.XXXXXX") || erro "nao consegui criar a pasta temporaria de compilacao em $PROJ (sem permissao de escrita na pasta do projeto?)."
limpar_stage() {
  if [ -n "${STAGE:-}" ] && [ -d "$STAGE" ] && [ ! -L "$STAGE" ]; then rm -rf -- "$STAGE"; fi
}
trap limpar_stage EXIT
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM
mkdir -p "$STAGE/gen" "$STAGE/classes" "$STAGE/dex" || erro "nao consegui preparar a pasta temporaria de compilacao."
# build/ so recebe o APK final. Limpeza apenas dos intermediarios que
# versoes antigas deixavam la: link e recusado antes, rm sem barra final
# nunca segue symlink, e so nomes conhecidos sao apagados.
[ -L build ] && erro "'build' e um link simbolico. Apague o link e compile de novo."
mkdir -p build || erro "nao consegui criar a pasta build/ em $PROJ."
for f in build/unsigned.apk build/packed.apk build/aligned.apk build/sources.txt build/d8-args.txt; do
  if [ -L "$f" ] || [ -f "$f" ]; then rm -f -- "$f"; fi
done
for d in build/gen build/classes build/dex; do
  [ -L "$d" ] && erro "'$d' e um link simbolico. Apague o link e compile de novo."
  if [ -d "$d" ]; then rm -rf -- "$d" || erro "nao consegui limpar '$d' antigo."; fi
done

echo "[1/6] Recursos e manifesto (aapt)..."
RES=""; [ -d res ] && RES="-S res"
AST=""; [ -d assets ] && AST="-A assets"
# shellcheck disable=SC2086
/usr/bin/aapt package -f -M AndroidManifest.xml $RES $AST -I "$ANDROID_JAR" -J "$STAGE/gen" -F "$STAGE/unsigned.apk" || { echo "ERRO na etapa de recursos/manifesto (aapt). Veja a mensagem acima."; exit 1; }
echo "[2/6] Compilando Java (ecj)..."
# Argfile do ecj com cada fonte entre aspas (nome com espaco nao quebra);
# nomes com controle/@/aspas ja foram recusados na validacao.
find src "$STAGE/gen" -name '*.java' 2>/dev/null | while IFS= read -r f; do
  printf '"%s"\n' "$(printf '%s' "$f" | sed 's/\\/\\\\/g; s/"/\\"/g')"
done > "$STAGE/sources.txt"
[ -s "$STAGE/sources.txt" ] || { echo "ERRO: nenhum arquivo .java em src/"; exit 1; }
CP="$ANDROID_JAR"
for j in libs/*.jar; do [ -f "$j" ] && CP="$CP:$j"; done
# shellcheck disable=SC2086
"$JAVA" $JVM -Xmx384m -cp /usr/share/java/ecj.jar org.eclipse.jdt.internal.compiler.batch.Main -1.8 -proc:none -nowarn -cp "$CP" -d "$STAGE/classes" @"$STAGE/sources.txt" || { echo "ERRO de compilacao Java. Veja as mensagens acima (arquivo e linha)."; exit 1; }
echo "[3/6] Gerando classes.dex (d8)..."
# Argfile seguro do d8: um caminho por linha, sem word-splitting nem glob —
# nome com espaco, '-' ou '@' no meio nao vira opcao nem quebra a linha de
# comando (nome comecando com '@' ja foi recusado na validacao).
# libs/*.jar so entra se existir de verdade (loop), e o d8 roda UMA vez,
# com o erro real visivel (sem fallback silencioso que escondia a causa).
find "$STAGE/classes" -name '*.class' > "$STAGE/d8-args.txt"
for j in libs/*.jar; do [ -f "$j" ] && printf '%s\n' "$j" >> "$STAGE/d8-args.txt"; done
[ -s "$STAGE/d8-args.txt" ] || { echo "ERRO: nenhuma classe compilada p/ gerar o dex."; exit 1; }
# shellcheck disable=SC2086
"$JAVA" $JVM -Xmx512m -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 26 --lib "$ANDROID_JAR" --output "$STAGE/dex" @"$STAGE/d8-args.txt" || { echo "ERRO ao gerar o dex (d8). Veja a mensagem acima."; exit 1; }
[ -f "$STAGE/dex/classes.dex" ] || { echo "ERRO: d8 nao gerou classes.dex."; exit 1; }
echo "[4/6] Empacotando APK..."
cp "$STAGE/unsigned.apk" "$STAGE/packed.apk"
# Multi-dex: empacota TODOS os classes*.dex gerados, nao so o primeiro
for dex in "$STAGE"/dex/classes*.dex; do
  [ -f "$dex" ] || continue
  (cd "$STAGE/dex" && /usr/bin/aapt add ../packed.apk "$(basename "$dex")" >/dev/null) || { echo "ERRO ao adicionar $(basename "$dex") ao APK."; exit 1; }
done
echo "[5/6] Alinhando (zipalign)..."
/usr/bin/zipalign -f 4 "$STAGE/packed.apk" "$STAGE/aligned.apk" || { echo "ERRO no zipalign."; exit 1; }
echo "[6/6] Assinando (chave de debug local)..."
KS="$HOME/.alforge/debug.keystore"
[ -L "$HOME/.alforge" ] && erro "'$HOME/.alforge' e um link simbolico; a chave de assinatura nao pode morar atras de link. Apague o link e compile de novo."
mkdir -p "$HOME/.alforge" || erro "nao consegui criar $HOME/.alforge p/ a chave de assinatura."
chmod 700 "$HOME/.alforge" 2>/dev/null
[ -L "$KS" ] && erro "'$KS' e um link simbolico; a chave de assinatura nao pode ser link. Apague o link e compile de novo."
if [ -e "$KS" ] && [ ! -f "$KS" ]; then erro "'$KS' existe mas nao e arquivo comum. Renomeie e compile de novo."; fi
if [ ! -f "$KS" ]; then
  # Erro do keytool nao e suprimido: so aparece se falhar (a causa importa)
  if ! KT_OUT="$("$KEYTOOL" -J-Duser.timezone=UTC -genkeypair -keystore "$KS" -storepass android -keypass android -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 -dname "CN=ALFORGE Debug,O=ALFORGE,C=BR" 2>&1)"; then
    echo "ERRO ao gerar a chave de assinatura local:"
    printf '%s\n' "$KT_OUT"
    exit 1
  fi
  echo "Chave de debug criada em ~/.alforge/debug.keystore"
fi
chmod 600 "$KS" 2>/dev/null
# shellcheck disable=SC2086
"$JAVA" $JVM -Xmx256m -cp /usr/share/java/apksigner.jar:/usr/share/java/apksig.jar com.android.apksigner.ApkSignerTool sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --out "$STAGE/$NAME.apk" "$STAGE/aligned.apk" || { echo "ERRO ao assinar o APK."; exit 1; }
# shellcheck disable=SC2086
"$JAVA" $JVM -Xmx256m -cp /usr/share/java/apksigner.jar:/usr/share/java/apksig.jar com.android.apksigner.ApkSignerTool verify "$STAGE/$NAME.apk" || { echo "ERRO: assinatura do APK nao verificou."; exit 1; }
# Publica o APK final: mv (rename) substitui o destino sem seguir symlink —
# se build/<nome>.apk for link p/ fora, o link e trocado, o alvo nao e tocado.
OUT="build/$NAME.apk"
[ -L build ] && erro "'build' e um link simbolico. Apague o link e compile de novo."
mkdir -p build || erro "nao consegui criar a pasta build/ em $PROJ."
if [ -d "$OUT" ] && [ ! -L "$OUT" ]; then erro "'$OUT' e uma pasta, nao um arquivo. Renomeie a pasta e compile de novo."; fi
mv -f -- "$STAGE/$NAME.apk" "$OUT" || erro "nao consegui gravar o APK final em $PROJ/$OUT."
SIZE=$(wc -c < "$OUT" | tr -d ' ')
echo "AVISO: assinado com chave de DEBUG local (senha padrao conhecida) — nao publique assim em loja; p/ publicar, gere sua propria chave."
echo "OK: APK pronto e assinado: $PROJ/$OUT ($SIZE bytes)"
echo "APK_PATH=$PROJ/$OUT"
