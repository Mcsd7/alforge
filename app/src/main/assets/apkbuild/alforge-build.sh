#!/bin/sh
# alforge-build — compila um projeto Android simples em APK assinado, 100% no celular.
# Uso: alforge-build [pasta-do-projeto]   (padrao: pasta atual)
# Projeto: AndroidManifest.xml + src/**/*.java (+ res/, assets/, libs/*.jar opcionais)
# Saida:   <projeto>/build/<nome-da-pasta>.apk  (assinado com chave de debug local)
set -u
export TZ="${TZ:-UTC}"
PROJ="${1:-.}"
cd "$PROJ" 2>/dev/null || { echo "ERRO: pasta do projeto nao encontrada: $PROJ"; exit 1; }
PROJ="$(pwd)"
NAME="$(basename "$PROJ" | tr -cd 'A-Za-z0-9._-')"
[ -n "$NAME" ] || NAME="app"
ANDROID_JAR=/usr/local/alforge-apk/android.jar
R8_JAR=/usr/local/alforge-apk/r8.jar
JAVA=/usr/local/jdk/bin/java
KEYTOOL=/usr/local/jdk/bin/keytool
# JVM leve p/ celular fraco: GC serial + sem JIT tiered (startup rapido, pouca RAM)
JVM="-XX:+UseSerialGC -XX:TieredStopAtLevel=1"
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
[ -f AndroidManifest.xml ] || { echo "ERRO: AndroidManifest.xml nao encontrado em $PROJ"; echo "Modelo pronto: cp -r /usr/local/share/alforge/template ~/workspace/meu-app"; exit 1; }
# build/ nunca pode ser symlink (apontaria a limpeza/escrita p/ fora do projeto)
for d in build build/gen build/classes build/dex; do
  if [ -L "$d" ]; then echo "ERRO: '$d' e um link simbolico. Apague o link e compile de novo."; exit 1; fi
done
# Limpeza total dos intermediarios: nada de classe/dex/APK velho vazando p/ este build
rm -rf build/gen build/classes build/dex
rm -f build/unsigned.apk build/packed.apk build/aligned.apk build/sources.txt build/d8-args.txt
mkdir -p build/gen build/classes build/dex
echo "[1/6] Recursos e manifesto (aapt)..."
RES=""; [ -d res ] && RES="-S res"
AST=""; [ -d assets ] && AST="-A assets"
# shellcheck disable=SC2086
/usr/bin/aapt package -f -M AndroidManifest.xml $RES $AST -I "$ANDROID_JAR" -J build/gen -F build/unsigned.apk || { echo "ERRO na etapa de recursos/manifesto (aapt). Veja a mensagem acima."; exit 1; }
echo "[2/6] Compilando Java (ecj)..."
# Argfile do ecj com cada fonte entre aspas (nome com espaco nao quebra)
find src build/gen -name '*.java' 2>/dev/null | while IFS= read -r f; do
  printf '"%s"\n' "$(printf '%s' "$f" | sed 's/\\/\\\\/g; s/"/\\"/g')"
done > build/sources.txt
[ -s build/sources.txt ] || { echo "ERRO: nenhum arquivo .java em src/"; exit 1; }
CP="$ANDROID_JAR"
for j in libs/*.jar; do [ -f "$j" ] && CP="$CP:$j"; done
# shellcheck disable=SC2086
"$JAVA" $JVM -Xmx384m -cp /usr/share/java/ecj.jar org.eclipse.jdt.internal.compiler.batch.Main -1.8 -proc:none -nowarn -cp "$CP" -d build/classes @build/sources.txt || { echo "ERRO de compilacao Java. Veja as mensagens acima (arquivo e linha)."; exit 1; }
echo "[3/6] Gerando classes.dex (d8)..."
# Argfile seguro do d8: um caminho por linha, sem word-splitting nem glob —
# nome com espaco, '-' ou '@' nao vira opcao nem quebra a linha de comando.
# libs/*.jar so entra se existir de verdade (loop), e o d8 roda UMA vez,
# com o erro real visivel (sem fallback silencioso que escondia a causa).
find build/classes -name '*.class' > build/d8-args.txt
for j in libs/*.jar; do [ -f "$j" ] && printf '%s\n' "$j" >> build/d8-args.txt; done
[ -s build/d8-args.txt ] || { echo "ERRO: nenhuma classe compilada p/ gerar o dex."; exit 1; }
# shellcheck disable=SC2086
"$JAVA" $JVM -Xmx512m -cp "$R8_JAR" com.android.tools.r8.D8 --release --min-api 26 --lib "$ANDROID_JAR" --output build/dex @build/d8-args.txt || { echo "ERRO ao gerar o dex (d8). Veja a mensagem acima."; exit 1; }
[ -f build/dex/classes.dex ] || { echo "ERRO: d8 nao gerou classes.dex."; exit 1; }
echo "[4/6] Empacotando APK..."
cp build/unsigned.apk build/packed.apk
# Multi-dex: empacota TODOS os classes*.dex gerados, nao so o primeiro
for dex in build/dex/classes*.dex; do
  [ -f "$dex" ] || continue
  (cd build/dex && /usr/bin/aapt add ../packed.apk "$(basename "$dex")" >/dev/null) || { echo "ERRO ao adicionar $(basename "$dex") ao APK."; exit 1; }
done
echo "[5/6] Alinhando (zipalign)..."
/usr/bin/zipalign -f 4 build/packed.apk build/aligned.apk || { echo "ERRO no zipalign."; exit 1; }
echo "[6/6] Assinando (chave de debug local)..."
KS="$HOME/.alforge/debug.keystore"
mkdir -p "$HOME/.alforge"
chmod 700 "$HOME/.alforge" 2>/dev/null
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
OUT="build/$NAME.apk"
# shellcheck disable=SC2086
"$JAVA" $JVM -Xmx256m -cp /usr/share/java/apksigner.jar:/usr/share/java/apksig.jar com.android.apksigner.ApkSignerTool sign --ks "$KS" --ks-pass pass:android --key-pass pass:android --out "$OUT" build/aligned.apk || { echo "ERRO ao assinar o APK."; exit 1; }
# shellcheck disable=SC2086
"$JAVA" $JVM -Xmx256m -cp /usr/share/java/apksigner.jar:/usr/share/java/apksig.jar com.android.apksigner.ApkSignerTool verify "$OUT" || { echo "ERRO: assinatura do APK nao verificou."; exit 1; }
SIZE=$(wc -c < "$OUT")
echo "OK: APK pronto e assinado: $PROJ/$OUT ($SIZE bytes)"
echo "APK_PATH=$PROJ/$OUT"
