#!/usr/bin/env bash
# P1/P7 com uma dependência pausada (docker compose pause): compras contínuas durante a pausa,
# unpause, compras depois, balanço (assentos, vendas por status, bônus por cid) e disjuntores.
#
# Uso: tests/parte2/scripts/pausa.sh <airlineshub|exchange|fidelity> [voo]
#
#   0. AQUECER=1 (padrão): uma compra em cada um dos 7 dias do voo, para o cache de preço;
#   1. pausa o serviço e faz N compras (padrão 30), uma por segundo, alternando os 7 dias;
#   2. opcional: EXTRA_PAUSA=s mantém pausado mais s segundos; REINICIAR_PAUSADO=1 reinicia o
#      IMDTravel com o serviço ainda pausado;
#   3. despausa e faz DEPOIS compras (padrão 15), uma por segundo;
#   4. espera 15 s (e o outbox esvaziar) e faz o balanço.
#
# Variáveis: OUT, NOME, N, DEPOIS, AQUECER, EXTRA_PAUSA, REINICIAR_PAUSADO.
source "$(dirname "$0")/comum.sh"
[ $# -ge 1 ] || { sed -n '2,15p' "$ESTE"; exit 2; }
SVC="$1"; VOO="${2:-IMD100}"
N="${N:-30}"; DEPOIS="${DEPOIS:-15}"; AQUECER="${AQUECER:-1}"
NOME="${NOME:-pausa-$SVC}"; TXT="$OUT/$NOME.txt"
U="pau$(date +%s)"
dia() { echo "2026-12-0$(( ($1 % 7) + 1 ))"; }
assentos_total() { local s=0 d; for d in 1 2 3 4 5 6 7; do s=$(( s + $(docker compose exec -T airlineshub curl -s "http://localhost:8080/flight?flight=$VOO&day=2026-12-0$d" | jq -r .seatsAvailable) )); done; echo $s; }

# Compras em paralelo, uma por segundo; imprime "i +t status tempo corpo" (t desde $2).
rajada() {
    local qtd="$1" desde="$2" prefixo="$3" tmp i; tmp="$(mktemp -d)"
    for i in $(seq 1 "$qtd"); do
        ( t=$(awk "BEGIN{print $(date +%s.%N) - $desde}"); r="$(comprar "$VOO" "$(dia "$i")" "$U" "$U-$prefixo$i")"
          printf '%-4s +%5.1fs  %s\n' "$prefixo$i" "$t" "$r" > "$tmp/$i" ) &
        [ "$i" -lt "$qtd" ] && sleep 1
    done
    wait
    for i in $(seq 1 "$qtd"); do cat "$tmp/$i"; done
    rm -rf "$tmp"
}

{
echo "# pausa.sh $SVC $VOO N=$N DEPOIS=$DEPOIS EXTRA_PAUSA=${EXTRA_PAUSA:-0} REINICIAR_PAUSADO=${REINICIAR_PAUSADO:-0} usuário=$U"
cabecalho
T0="$(agora_utc)"
if [ "$AQUECER" = 1 ]; then
    for d in 1 2 3 4 5 6 7; do comprar "$VOO" "2026-12-0$d" "$U-aquece" "$U-aquece$d" >/dev/null; done
    echo "cache aquecido: 7 compras de $VOO (usuário $U-aquece)"
fi
ANTES="$(assentos_total)"
echo "assentos livres de $VOO (7 dias) antes: $ANTES"
echo "health: $(health)"
echo
echo "== 1. docker compose pause $SVC e $N compras, uma por segundo"
docker compose pause "$SVC" 2>&1 | tail -1
TP="$(date +%s.%N)"
rajada "$N" "$TP" p
if [ "${REINICIAR_PAUSADO:-0}" = 1 ]; then
    echo "health antes do reinício: $(health)"
    docker compose restart imdtravel >/dev/null 2>&1; docker compose up -d --no-deps --wait imdtravel >/dev/null 2>&1
    echo "IMDTravel reiniciado com $SVC pausado; health: $(health)"
fi
[ "${EXTRA_PAUSA:-0}" -gt 0 ] && { echo "mantendo $SVC pausado mais ${EXTRA_PAUSA} s"; sleep "$EXTRA_PAUSA"; }
echo "health no fim da pausa: $(health)"
echo
echo "== 2. docker compose unpause $SVC ($(awk "BEGIN{printf \"%.1f\", $(date +%s.%N) - $TP}") s depois da pausa) e $DEPOIS compras"
TUN="$(agora_utc)"; TU="$(date +%s.%N)"
docker compose unpause "$SVC" 2>&1 | tail -1
rajada "$DEPOIS" "$TU" d
echo "(tempo contado a partir do unpause)"
echo
echo "== 3. Balanço (15 s depois, e o outbox vazio)"
sleep 15; for i in $(seq 1 120); do [ "$(pendentes)" = 0 ] && break; sleep 0.5; done
DEPOIS_ASSENTOS="$(assentos_total)"
echo "assentos consumidos (7 dias):          $(( ANTES - DEPOIS_ASSENTOS ))  ($ANTES → $DEPOIS_ASSENTOS)"
echo "vendas em /sales do usuário, por status: $(curl -s "$IMDTRAVEL/sales" | jq -c --arg u "$U" '[.[] | select(.user == $u) | .status] | group_by(.) | map({(.[0]): length}) | add // {}')"
echo "bônus por cid:                          $(pontos_por_cid "$U")"
echo "health:                                 $(health)"
echo "transições dos disjuntores:"
logs_json "$T0" imdtravel | jq -r 'select((.event|startswith("disjuntor.")) and .event!="disjuntor.chamada_recusada") | "  \(.ts[11:23]) \(.event) \(.disjuntor) \(.motivo)"'
echo "chamadas recusadas: $(logs_json "$T0" imdtravel | jq -r 'select(.event=="disjuntor.chamada_recusada") | .disjuntor' | sort | uniq -c | tr -s ' ' | tr '\n' ';')"
echo "requisições recebidas por $SVC a partir do unpause: $(tests/parte2/scripts/chamadas-por-dependencia.sh "$SVC" "$TUN" "$(agora_utc)")"
logs_json "$T0" imdtravel "$SVC" | jq -c --arg u "$U" "$FILTRO_EVENTOS" | jq -s -c 'sort_by(.ts)[]' > "$OUT/logs/$NOME.log"
} 2>&1 | tee "$TXT"
