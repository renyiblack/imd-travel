#!/usr/bin/env bash
# gerar.sh — monta docs/parte3/relatorio.html a partir de relatorio.src.html e exporta o PDF.
#
# Uso: ./docs/parte3/gerar.sh [pasta-das-execucoes]   (padrão: a mais recente em evidencias/saidas/)
#
# Diretivas na fonte (uma por linha):
#   <!--CODIGO caminho/Arquivo.java 10-25-->  trecho da tag FAULT-TOLERANT, com os números de linha
#                                            (caminho relativo a src/main/java/br/ufrn/imd/imdtravel/)
#   <!--INCLUI caminho-->                    conteúdo de um arquivo (relativo à raiz do repositório),
#                                            com {{EXEC}} trocado pela pasta das execuções
#   <!--TRECHO caminho N [filtro]-->         as N primeiras linhas de evento JSON (que passam no filtro jq) de
#                                            evidencias/trechos/, resumidas (sem msg/logger)
# PDF: Edge ou Chrome headless (Windows), ou chromium/google-chrome (Linux).

set -u
AQUI="$(cd "$(dirname "$0")" && pwd)"
RAIZ="$(cd "$(git -C "$AQUI" rev-parse --show-toplevel)" && pwd)"
EXEC="${1:-$(ls -d "$RAIZ"/evidencias/saidas/*/ 2>/dev/null | sort | tail -1)}"
EXEC="$(cd "${EXEC%/}" && pwd)" || { echo "pasta das execuções não encontrada" >&2; exit 1; }
EXEC_REL="${EXEC#"$RAIZ"/}"
FONTE="$AQUI/relatorio.src.html"
SAIDA="$AQUI/relatorio.html"
BASE="src/main/java/br/ufrn/imd/imdtravel"

# Gráfico do tempo de resposta (execução 1 de cada versão), se ainda não existe.
if [ ! -f "$RAIZ/$EXEC_REL/grafico.svg" ] && [ -f "$RAIZ/$EXEC_REL/baseline-1/compras.jsonl" ] \
        && [ -f "$RAIZ/$EXEC_REL/fault-tolerant-1/compras.jsonl" ]; then
    "$RAIZ/evidencias/grafico.sh" "$RAIZ/$EXEC_REL/baseline-1" "$RAIZ/$EXEC_REL/fault-tolerant-1" > "$RAIZ/$EXEC_REL/grafico.svg"
fi

esc() { sed -e 's/&/\&amp;/g' -e 's/</\&lt;/g' -e 's/>/\&gt;/g'; }

while IFS= read -r l || [ -n "$l" ]; do
    l="${l%$'\r'}"
    case "$l" in
        *'<!--CODIGO '*)
            arg="${l#*<!--CODIGO }"; arg="${arg%%-->*}"
            arq="${arg% *}"; faixa="${arg##* }"; ini="${faixa%-*}"; fim="${faixa#*-}"
            echo "<div class=\"cod\"><div class=\"arq\">$arq:$ini-$fim <span>(tag FAULT-TOLERANT)</span></div><pre>"
            git -C "$RAIZ" show "FAULT-TOLERANT:$BASE/$arq" | tr -d '\r' | sed -n "${ini},${fim}p" | esc \
                | awk -v n="$ini" '{ printf "<i>%4d</i> %s\n", n++, $0 }'
            echo "</pre></div>"
            ;;
        *'<!--INCLUI '*)
            arq="${l#*<!--INCLUI }"; arq="${arq%%-->*}"; arq="${arq//\{\{EXEC\}\}/$EXEC_REL}"
            if [ -f "$RAIZ/$arq" ]; then cat "$RAIZ/$arq"; else echo "<p class=\"falta\">(falta $arq)</p>"; fi
            ;;
        *'<!--TABELA '*)
            # Tabela Markdown (| a | b |) → <table>; a 1ª linha é o cabeçalho; **x** vira <b>x</b>.
            arg="${l#*<!--TABELA }"; arg="${arg%%-->*}"; arq="${arg%% *}"; faixa=""; [ "$arg" != "$arq" ] && faixa="${arg#* }"
            arq="${arq//\{\{EXEC\}\}/$EXEC_REL}"; de=1; ate=99999; [ -n "$faixa" ] && { de="${faixa%-*}"; ate="${faixa#*-}"; }
            if [ -f "$RAIZ/$arq" ]; then
                grep '^|' "$RAIZ/$arq" | grep -v '^|---' | awk -v de="$de" -v ate="$ate" 'NR == 1 || (NR - 1 >= de && NR - 1 <= ate)' | esc | sed -e 's/\*\*\([^*]*\)\*\*/<b>\1<\/b>/g' -e 's/`\([^`]*\)`/<code>\1<\/code>/g' \
                    | awk -F'|' 'NR == 1 { printf "<table class=\"res\"><tr>"; for (i = 2; i < NF; i++) printf "<th%s>%s</th>", (i > 2 ? " class=\"n\"" : ""), $i; print "</tr>"; next }
                                 { printf "<tr>"; for (i = 2; i < NF; i++) printf "<td%s>%s</td>", (i > 2 ? " class=\"n\"" : ""), $i; print "</tr>" }
                                 END { print "</table>" }'
            else
                echo "<p class=\"falta\">(falta $arq)</p>"
            fi
            ;;
        *'<!--PRE '*)
            arg="${l#*<!--PRE }"; arg="${arg%%-->*}"; arq="${arg%% *}"; n=99999; [ "$arg" != "$arq" ] && n="${arg#* }"
            arq="${arq//\{\{EXEC\}\}/$EXEC_REL}"
            echo "<pre class=\"log\">"
            if [ -f "$RAIZ/$arq" ]; then tr -d '\r' < "$RAIZ/$arq" | head -"$n" | esc; else echo "(falta $arq)"; fi
            echo "</pre>"
            ;;
        *'<!--TRECHO '*)
            # <!--TRECHO caminho N [filtro jq]-->: as N primeiras linhas de evento que passam no filtro.
            arg="${l#*<!--TRECHO }"; arg="${arg%%-->*}"
            arq="${arg%% *}"; resto="${arg#* }"; n="${resto%% *}"; filtro="${resto#"$n"}"
            filtro="${filtro# }"; [ -n "$filtro" ] || filtro="true"
            arq="${arq//\{\{EXEC\}\}/$EXEC_REL}"
            echo "<pre class=\"log\">"
            if [ -f "$RAIZ/$arq" ]; then
                grep '^{' "$RAIZ/$arq" | jq -c "select($filtro)" 2>/dev/null | head -"$n" \
                    | jq -r '"\(.ts[11:23] // "") \(.svc // "") \(.event // "")  "
                             + (del(.ts, .svc, .event, .msg, .logger, .level, .cidGerado) | with_entries(select(.value != null)) | tostring)' \
                    | cut -c1-250 | esc
            else
                echo "(falta $arq)"
            fi
            echo "</pre>"
            ;;
        *) printf '%s\n' "${l//\{\{EXEC\}\}/$EXEC_REL}" ;;
    esac
done < "$FONTE" > "$SAIDA"
echo "gerado: $SAIDA (execuções: $EXEC_REL)"

nav=""
for c in "/c/Program Files (x86)/Microsoft/Edge/Application/msedge.exe" \
         "/c/Program Files/Google/Chrome/Application/chrome.exe" \
         "$(command -v chromium 2>/dev/null)" "$(command -v google-chrome 2>/dev/null)"; do
    [ -n "$c" ] && [ -x "$c" ] && { nav="$c"; break; }
done
[ -n "$nav" ] || { echo "sem Edge/Chrome para exportar o PDF" >&2; exit 0; }
nativo() { if command -v cygpath >/dev/null 2>&1; then cygpath -w "$1"; else echo "$1"; fi; }
url="file:///$(nativo "$SAIDA" | tr '\\' '/')"
"$nav" --headless=new --disable-gpu --no-pdf-header-footer --print-to-pdf-no-header \
    --print-to-pdf="$(nativo "$AQUI/relatorio.pdf")" "$url" >/dev/null 2>&1
ls -la "$AQUI/relatorio.pdf"
