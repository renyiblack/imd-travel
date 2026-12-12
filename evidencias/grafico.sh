#!/usr/bin/env bash
# grafico.sh — SVG do tempo de resposta de cada compra × instante de disparo, uma faixa por execução.
#
# Uso: ./evidencias/grafico.sh <execucao-1> [execucao-2 ...] > grafico.svg
# Cor por resposta: 201 verde, 200 âmbar, 500 vermelho, sem resposta preto. Linha tracejada: prazo (5 s).

set -u
[ $# -ge 1 ] || { echo "uso: grafico.sh <execucao> [...]" >&2; exit 2; }

W=1160; FAIXA=190; ML=56; MR=16; MT=26; MB=34
H=$(( $# * (FAIXA + MT + MB) ))
YMAX=12  # segundos no eixo (acima disso, o ponto fica no topo, com um triângulo)

echo "<svg xmlns=\"http://www.w3.org/2000/svg\" width=\"$W\" height=\"$H\" font-family=\"Segoe UI, Arial, sans-serif\" font-size=\"12\">"
y0=0
for d in "$@"; do
    nome="$(jq -r '"\(.versao) · \(.commit[0:7])"' "$d/meta.json")"
    rot="$(basename "$d")"
    jq -r --slurpfile m "$d/meta.json" '
        ($m[0].compras) as $n | . as $c
        | "\(.i) \(.status) \(.tempoS)"' "$d/compras.jsonl" \
    | awk -v W="$W" -v F="$FAIXA" -v ML="$ML" -v MR="$MR" -v MT="$MT" -v y0="$y0" -v YMAX="$YMAX" \
          -v nome="$nome" -v rot="$rot" '
        { i[NR] = $1; s[NR] = $2; t[NR] = $3; if ($1 > n) n = $1 }
        END {
            top = y0 + MT; base = top + F; larg = W - ML - MR
            printf "<text x=\"%d\" y=\"%d\" font-weight=\"600\" font-size=\"13\">%s — %s</text>\n", ML, top - 8, rot, nome
            printf "<rect x=\"%d\" y=\"%d\" width=\"%d\" height=\"%d\" fill=\"#fafbfd\" stroke=\"#d5dbe4\"/>\n", ML, top, larg, F
            for (v = 0; v <= YMAX; v += 2) {
                y = base - v / YMAX * F
                printf "<line x1=\"%d\" x2=\"%d\" y1=\"%.1f\" y2=\"%.1f\" stroke=\"#e6e9ef\"/>", ML, ML + larg, y, y
                printf "<text x=\"%d\" y=\"%.1f\" text-anchor=\"end\" fill=\"#6b7586\">%d s</text>\n", ML - 6, y + 4, v
            }
            yp = base - 5 / YMAX * F
            printf "<line x1=\"%d\" x2=\"%d\" y1=\"%.1f\" y2=\"%.1f\" stroke=\"#c0392b\" stroke-dasharray=\"6 4\"/>", ML, ML + larg, yp, yp
            printf "<text x=\"%d\" y=\"%.1f\" text-anchor=\"end\" fill=\"#c0392b\" font-size=\"11\">prazo 5 s</text>\n", ML + larg - 4, yp - 4
            for (k = 1; k <= NR; k++) {
                x = ML + (i[k] - 0.5) / n * larg
                v = t[k]; acima = (v > YMAX); if (acima) v = YMAX
                y = base - v / YMAX * F
                cor = (s[k] == "201") ? "#2e8b57" : (s[k] == "200") ? "#d4a017" : (s[k] == "000") ? "#111" : "#d0402b"
                if (acima) printf "<path d=\"M%.1f %.1f l-4 7 h8 z\" fill=\"%s\"/>", x, y, cor
                else printf "<circle cx=\"%.1f\" cy=\"%.1f\" r=\"3.2\" fill=\"%s\" fill-opacity=\"0.85\"/>", x, y, cor
            }
            print ""
            printf "<text x=\"%d\" y=\"%d\" fill=\"#6b7586\" font-size=\"11\">compra nº (disparada a cada 500 ms) →</text>\n", ML, base + 16
            lx = ML + larg - 330
            printf "<circle cx=\"%d\" cy=\"%d\" r=\"4\" fill=\"#2e8b57\"/><text x=\"%d\" y=\"%d\">201</text>", lx, base + 13, lx + 8, base + 17
            printf "<circle cx=\"%d\" cy=\"%d\" r=\"4\" fill=\"#d4a017\"/><text x=\"%d\" y=\"%d\">200 sale-unconfirmed</text>", lx + 50, base + 13, lx + 58, base + 17
            printf "<circle cx=\"%d\" cy=\"%d\" r=\"4\" fill=\"#d0402b\"/><text x=\"%d\" y=\"%d\">500</text>", lx + 200, base + 13, lx + 208, base + 17
            printf "<circle cx=\"%d\" cy=\"%d\" r=\"4\" fill=\"#111\"/><text x=\"%d\" y=\"%d\">sem resposta</text>\n", lx + 245, base + 13, lx + 253, base + 17
        }'
    y0=$(( y0 + FAIXA + MT + MB ))
done
echo "</svg>"
