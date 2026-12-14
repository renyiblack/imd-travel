#!/usr/bin/env bash
# Quantas requisições um serviço recebeu num intervalo, por caminho, e quantas por minuto; no
# Fidelity, também quantos crashes começaram. Ignora /health e as leituras do próprio cenario.sh
# (cid terminado em "-leitura").
# Uso: tests/parte2/scripts/chamadas-por-dependencia.sh <servico> <desde-UTC> <ate-UTC>
source "$(dirname "$0")/comum.sh"
[ $# -eq 3 ] || { sed -n '2,5p' "$ESTE"; exit 2; }
svc="$1"; desde="$2"; ate="$3"
seg=$(( $(date -d "$ate" +%s) - $(date -d "$desde" +%s) )); [ "$seg" -lt 1 ] && seg=1
logs_json "$desde" "$svc" | jq -s -c --arg ate "$ate" --argjson seg "$seg" '
  [.[] | select(.ts <= $ate)] as $l
  | ($l | map(select(.event=="requisicao.recebida" and ((.path//"")|startswith("/health")|not)
                      and (((.cid//"")|endswith("-leitura"))|not)))) as $r
  | { segundos: $seg,
      requisicoes: ($r|length),
      porMinuto: (($r|length) * 60 / $seg | . * 10 | round / 10),
      porCaminho: ($r | group_by(.path|split("?")[0]) | map({(.[0].path|split("?")[0]): length}) | add // {}),
      crashes: ($l | map(select(.event=="falha.crash.inicio")) | length) }'
