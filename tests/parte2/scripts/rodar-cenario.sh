#!/usr/bin/env bash
# Roda o cenario.sh do professor (sem alterá-lo) guardando a saída completa e os logs da execução.
# Usa MANTER=1 para coletar os logs da dependência antes de ela ser recriada e, em seguida, faz o
# mesmo que o desligar_falha do script (recria a dependência e reinicia o IMDTravel).
#
# Uso: tests/parte2/scripts/rodar-cenario.sh <nome-dos-arquivos> <argumentos do cenario.sh...>
#   ex.: tests/parte2/scripts/rodar-cenario.sh crash-0.5-10-8 crash 0.5 10 8
# Variáveis: OUT; CEN_SH (outro script, ex. cenario-combinado.sh); LOGSVC (serviços nos logs);
#            RECRIAR (o que recriar no fim; padrão: a dependência da falha).
source "$(dirname "$0")/comum.sh"
[ $# -ge 2 ] || { sed -n '2,10p' "$ESTE"; exit 2; }
NOME="$1"; shift
SVC="$(servico_da_falha "$1")"
TXT="$OUT/$NOME.txt"
T0="$(agora_utc)"
{ echo "# Comando: ${CEN_SH:-./cenario.sh} $*  (com MANTER=1)"; cabecalho; } > "$TXT"
MANTER=1 ${CEN_SH:-./cenario.sh} "$@" 2>&1 | sem_cor > "$TXT.tmp"
{ echo "# FAULT_* durante o cenário:"; for s in airlineshub exchange fidelity; do echo "#   $s: $(docker compose exec -T "$s" printenv | tr -d '\r' | grep '^FAULT_' | sort | tr '\n' ' ')"; done; echo; cat "$TXT.tmp"; } >> "$TXT"
rm -f "$TXT.tmp"
U="$(grep -o 'usuário cen[0-9]*' "$TXT" | head -1 | awk '{print $2}')"
logs_json "$T0" imdtravel ${LOGSVC:-${SVC:-airlineshub exchange fidelity}} \
  | jq -c --arg u "${U:-cen}" "$FILTRO_EVENTOS" | jq -s -c 'sort_by(.ts)[]' > "$OUT/logs/$NOME.log"
if [ -n "$SVC" ]; then
    docker compose up -d --wait ${RECRIAR:-$SVC} >/dev/null 2>&1
    docker compose restart imdtravel >/dev/null 2>&1
    docker compose up -d --no-deps --wait imdtravel >/dev/null 2>&1
    echo "(falha desligada: ${RECRIAR:-$SVC} recriado e IMDTravel reiniciado)" >> "$TXT"
fi
sed -n '/== Compras/,/== Caminho/p' "$TXT" | grep -v '== Caminho'
echo "degradações: $(jq -r 'select(.event=="compra.concluida") | .degradations|tostring' "$OUT/logs/$NOME.log" | sort | uniq -c | tr -s ' ' | tr '\n' ';')  disjuntores abertos: $(jq -r 'select(.event=="disjuntor.aberto") | .disjuntor' "$OUT/logs/$NOME.log" | sort | uniq -c | tr -s ' ' | tr '\n' ';')"
