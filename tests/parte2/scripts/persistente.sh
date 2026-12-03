#!/usr/bin/env bash
# Falha persistente (P7): quanto a dependência é chamada enquanto falha e quanto tempo o sistema
# leva para voltar ao normal, sozinho, depois que a falha é desligada.
#
# Uso: tests/parte2/scripts/persistente.sh <tempo|omissao|resposta|crash> [p] [ttlSec] [compras]
#
#   1. MANTER=1 ./cenario.sh <falha> [p] [ttl] [compras] (padrão: 15 compras, 1 por segundo);
#   2. mantém a falha ligada mais OBS_S segundos (padrão 30), com o IMDTravel funcionando sozinho;
#   3. conta as requisições que a dependência recebeu da 1ª compra até o fim da observação
#      (por caminho e por minuto; no Fidelity, também os crashes) e as transições dos disjuntores;
#   4. desliga a falha recriando só a dependência, SEM reiniciar o IMDTravel;
#   5. faz DEPOIS compras (padrão 15, 1 por segundo) e mostra quando elas voltam ao normal;
#   6. no crash: espera o outbox esvaziar e conta as entradas por cid no Fidelity.
#
# Variáveis: OUT (pasta de saída), NOME (nome dos arquivos), OBS_S, DEPOIS, INTERVALO_DEPOIS (s entre
# as compras do passo 5, padrão 1), VOO_DEPOIS, DIA_DEPOIS.
# Para medir "sem disjuntor": CB_ENABLED=false (o cenario.sh recria o IMDTravel com essa env).
source "$(dirname "$0")/comum.sh"
[ $# -ge 1 ] || { sed -n '2,19p' "$ESTE"; exit 2; }
FALHA="$1"; shift
SVC="$(servico_da_falha "$FALHA")"; [ -n "$SVC" ] || { echo "falha desconhecida: $FALHA" >&2; exit 2; }
P="${1:-1}"; TTL="${2:-}"; COMPRAS="${3:-15}"
case "$FALHA" in tempo) TTL="${TTL:-8}" ;; omissao) TTL="${TTL:-5}" ;; resposta) TTL="${TTL:-0}" ;; crash) TTL="${TTL:-10}" ;; esac
OBS_S="${OBS_S:-30}"; DEPOIS="${DEPOIS:-15}"; INTERVALO_DEPOIS="${INTERVALO_DEPOIS:-1}"
VOO_DEPOIS="${VOO_DEPOIS:-IMD300}"; DIA_DEPOIS="${DIA_DEPOIS:-2026-12-06}"
NOME="${NOME:-persistente-$FALHA}"
TXT="$OUT/$NOME.txt"

{
echo "# persistente.sh $FALHA p=$P ttl=$TTL compras=$COMPRAS OBS_S=$OBS_S DEPOIS=$DEPOIS ($VOO_DEPOIS $DIA_DEPOIS) CB_ENABLED=${CB_ENABLED:-true}"
T0="$(agora_utc)"
echo
echo "== 1. Falha ligada: MANTER=1 ./cenario.sh $FALHA $P $TTL $COMPRAS"
MANTER=1 ./cenario.sh "$FALHA" "$P" "$TTL" "$COMPRAS" 2>&1 | sem_cor | sed -n '/== Compras/,/== Caminho/p' | grep -v '== Caminho'
cabecalho
U="$(logs_json "$T0" imdtravel | jq -r 'select(.event=="requisicao.recebida" and ((.cid//"")|test("^cen[0-9]+-1$"))) | .cid' | head -1 | sed 's/-1$//')"
T1="$(logs_json "$T0" imdtravel | jq -r --arg c "$U-1" 'select(.cid==$c and .event=="requisicao.recebida") | .ts' | head -1)"
echo "usuário $U; 1ª compra chegou às $T1"
echo
echo "== 2. Falha ainda ligada por mais $OBS_S s (IMDTravel sozinho: refresh, preenchimento, worker do bônus)"
sleep "$OBS_S"
T2="$(agora_utc)"
echo "health: $(health)"
echo
echo "== 3. O que a dependência recebeu de $T1 a $T2"
echo "$SVC: $(tests/parte2/scripts/chamadas-por-dependencia.sh "$SVC" "$T1" "$T2")"
echo "transições dos disjuntores (imdtravel):"
logs_json "$T1" imdtravel | jq -r --arg ate "$T2" 'select(.ts <= $ate and (.event|startswith("disjuntor.")) and .event!="disjuntor.chamada_recusada") | "  \(.ts[11:23]) \(.event) \(.disjuntor) \(.motivo) falhas=\(.falhas)/\(.chamadas)"'
echo "chamadas recusadas pelos disjuntores: $(logs_json "$T1" imdtravel | jq -r --arg ate "$T2" 'select(.ts <= $ate and .event=="disjuntor.chamada_recusada") | .disjuntor' | sort | uniq -c | tr -s ' ' | tr '\n' ';')"
echo "degradações das compras com a falha: $(logs_json "$T1" imdtravel | jq -r --arg u "$U-" 'select(.event=="compra.concluida" and ((.cid//"")|test("^"+$u+"[0-9]+$"))) | .degradations|tostring' | sort | uniq -c | tr -s ' ' | tr '\n' ';')"
echo "200 sale-unconfirmed das compras com a falha: $(logs_json "$T1" imdtravel | jq -r --arg u "$U-" 'select(.event=="venda.nao_confirmada" and ((.cid//"")|test("^"+$u+"[0-9]+$"))) | .cid' | wc -l)"
echo "respostas 500 das compras com a falha: $(logs_json "$T1" imdtravel | jq -r --arg u "$U-" 'select(.event=="compra.falhou" and ((.cid//"")|test("^"+$u+"[0-9]+$"))) | .erro' | sed 's/[0-9][0-9]* ms/N ms/g' | sort | uniq -c | tr -s ' ' | tr '\n' ';')"
echo
echo "== 4. Desligando a falha: recriando só $SVC (o IMDTravel NÃO é reiniciado)"
TOFF="$(agora_utc)"
docker compose up -d --wait "$SVC" >/dev/null 2>&1
echo "$SVC sem falha às $(agora_utc) (pedido às $TOFF): $(docker compose exec -T "$SVC" printenv | tr -d '\r' | grep '^FAULT_.*_P=' | tr '\n' ' ')"
echo
echo "== 5. $DEPOIS compras depois de desligar a falha, uma a cada $INTERVALO_DEPOIS s ($VOO_DEPOIS $DIA_DEPOIS, usuário $U-d)"
tmp="$(mktemp -d)"
toff_s=$(date -d "$TOFF" +%s.%N)
for i in $(seq 1 "$DEPOIS"); do
    ( t=$(awk "BEGIN{print $(date +%s.%N) - $toff_s}"); r="$(comprar "$VOO_DEPOIS" "$DIA_DEPOIS" "$U-d" "$U-d$i")"; printf '%-3s +%5.1fs  %s\n' "$i" "$t" "$r" > "$tmp/$i" ) &
    [ "$i" -lt "$DEPOIS" ] && sleep "$INTERVALO_DEPOIS"
done
wait
for i in $(seq 1 "$DEPOIS"); do cat "$tmp/$i"; done
rm -rf "$tmp"
echo "(tempo contado a partir do pedido para desligar a falha)"
echo "transições dos disjuntores depois de desligar:"
logs_json "$TOFF" imdtravel | jq -r 'select((.event|startswith("disjuntor.")) and .event!="disjuntor.chamada_recusada") | "  \(.ts[11:23]) \(.event) \(.disjuntor) \(.motivo)"'
if [ "$FALHA" = crash ]; then
    echo
    echo "== 6. Bônus: esperando o outbox esvaziar (até 90 s)"
    for i in $(seq 1 180); do [ "$(pendentes)" = 0 ] && break; sleep 0.5; done
    echo "health: $(health)"
    echo "entradas por cid ($U, compras com a falha): $(pontos_por_cid "$U")"
    echo "entradas por cid ($U-d, compras depois): $(pontos_por_cid "$U-d")"
    echo "bônus entregues pelo worker: $(logs_json "$T0" imdtravel | jq -r --arg u "$U" 'select(.event=="bonus.entregue" and ((.cid//"")|startswith($u))) | "\(.cid|split("-")|last):\(.origem)/t\(.tentativas)"' | tr '\n' ' ')"
fi
echo
echo "health final: $(health)"
# Logs da execução: imdtravel e a dependência, eventos de falha, disjuntores, bônus e a compra.
logs_json "$T0" imdtravel "$SVC" | jq -c --arg u "${U:-cen}" "$FILTRO_EVENTOS" | jq -s -c 'sort_by(.ts)[]' > "$OUT/logs/$NOME.log"
} 2>&1 | tee "$TXT"
