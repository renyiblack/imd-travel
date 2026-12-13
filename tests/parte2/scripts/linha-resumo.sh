#!/usr/bin/env bash
# Lê a saída de um cenário (rodar-cenario.sh ou pausa.sh) e imprime os números da tabela do RESUMO.md:
# compras, 201, 200, 500, outros, tempo máximo (s), assentos consumidos, vendas, bônus e taxas fora de
# [5,0 ; 6,0] devolvidas (nas 201, onde o cenario.sh mostra a taxa) / gravadas (aviso do cenario.sh).
# Uso: tests/parte2/scripts/linha-resumo.sh <saida.txt> [...]
source "$(dirname "$0")/comum.sh"
[ $# -ge 1 ] || { sed -n '2,5p' "$ESTE"; exit 2; }
for f in "$@"; do
    if grep -q '^# pausa.sh' "$f"; then
        # Linhas "p<i> +t  status tempo corpo" da rajada com a dependência pausada (e "d<i>" depois).
        sed -n '/^== 1\./,/^== 3\./p' "$f" | grep -E '^[pd][0-9]+ ' | awk -v arq="$(basename "$f")" \
            -v cons="$(grep -o 'assentos consumidos (7 dias): *[0-9-]*' "$f" | awk '{print $NF}')" \
            -v vendas="$(grep -o 'por status: {.*}' "$f" | sed 's/por status: //' | jq '[.[]] | add // 0')" \
            -v bonus="$(grep -o 'bônus por cid: *{.*}' "$f" | sed 's/bônus por cid: *//' | jq '.entradas')" '
            { l = $0; sub(/^[pd][0-9]+ +\+ */, "", l); split(l, c, " +"); st = c[2]; t = c[3] + 0
              n++; s[st]++; if (t > max) max = t }
            END { printf "%s | compras %d | 201 %d | 200 %d | 500 %d | outros %d | máx %.3f s | cons %s | vendas %s | bônus %s | taxa fora -/-\n",
                  arq, n, s["201"], s["200"], s["500"], n - s["201"] - s["200"] - s["500"], max, cons, vendas, bonus }'
    else
        sed -n '/^== Compras/,/^== Balanço/p' "$f" | grep -E '^ +[0-9]+ +\+[0-9]+ ' | awk -v arq="$(basename "$f")" \
            -v cons="$(grep -o 'assentos consumidos no AirlinesHub *[0-9-]*' "$f" | awk '{print $NF}')" \
            -v vendas="$(grep -o 'vendas registradas no IMDTravel (/sales) *[0-9]*' "$f" | awk '{print $NF}')" \
            -v bonus="$(grep -o 'bônus creditados no Fidelity *[0-9?]*' "$f" | awk '{print $NF}')" \
            -v grav="$(grep -o '⚠ [0-9]* venda(s) registrada(s) com taxa fora' "$f" | awk '{print $2}')" '
            { st = $3; t = $4; sub(/s$/, "", t); t += 0; n++; s[st]++; if (t > max) max = t
              if (st == "201" && match($0, /rate=[^ ]*/)) { r = substr($0, RSTART + 5, RLENGTH - 5); if (r !~ /^[0-9.]+$/ || r + 0 < 5 || r + 0 > 6) fora++ } }
            END { printf "%s | compras %d | 201 %d | 200 %d | 500 %d | outros %d | máx %.3f s | cons %s | vendas %s | bônus %s | taxa fora %d/%d\n",
                  arq, n, s["201"], s["200"], s["500"], n - s["201"] - s["200"] - s["500"], max, cons, vendas, bonus, fora, grav + 0 }'
    fi
done
