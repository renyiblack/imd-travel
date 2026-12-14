#!/usr/bin/env bash
# Testes das propriedades P1–P7 da Parte 2 (spec §4) e das combinações de falhas. Cada teste AFIRMA
# um critério objetivo (escrito no próprio teste) e imprime APROVADO ou REPROVADO com os valores
# medidos. No fim: resumo "N de M aprovados" e código de saída 1 se algum reprovou.
#
# Uso: tests/parte2/testes-propriedades.sh [P1 P2 P3 P4 P5 P6 P7 C ...]   (sem argumento: todas)
#   C = combinações de falhas (tempo + resposta, omissão + crash, tempo + resposta + crash).
#
# Cada cenário roda uma vez por execução e serve a todas as propriedades que o usam:
#   - recria as três dependências com as FAULT_* do cenário e reinicia o IMDTravel (como o cenario.sh);
#   - dispara as compras, uma por segundo, cada uma com cid próprio (X-Correlation-Id = <usuário>-i);
#   - guarda as respostas completas ($OUT/<cenário>.jsonl), as vendas do usuário em /sales, o estoque
#     antes/depois e os logs (imdtravel + dependências) da execução ($OUT/logs/<cenário>.log).
# O P7 reutiliza o persistente.sh (falha persistente, contagem de chamadas e volta ao normal).
#
# Variáveis: OUT (pasta das saídas; padrão tests/parte2-dev/propriedades).
# Requer: docker compose, curl, jq; o ambiente da Parte 2 no ar (docker compose up -d --wait).
: "${OUT:=$(cd "$(dirname "$0")/../.." && pwd)/tests/parte2-dev/propriedades}"
source "$(dirname "$0")/scripts/comum.sh"
case "${1:-}" in -h|--help) sed -n '2,18p' "$ESTE"; exit 0 ;; esac
for v in $(env | grep -o '^FAULT_[A-Z_]*'); do unset "$v"; done

LIMITE_S=5             # P1: limite de resposta da spec (5000 ms), medido pelo curl (time_total)
RAPIDA_MS=1500         # P7: uma compra recusada pelo disjuntor responde em até isso
MARGEM_VOLTA_S=5       # P7: folga além de CB_OPEN_MS para a volta ao normal
EXEC="pp$(date +%s)"   # prefixo dos usuários desta execução
RESULTADOS="$OUT/resultados.txt"; : > "$RESULTADOS"
declare -A FEITO
APROVADOS=0; TOTAL=0

titulo() { printf '\n== %s\n' "$*"; }
info()   { printf '   %s\n' "$*"; }

# confere <id> <critério> <medido> <expressão do test...>: registra APROVADO/REPROVADO.
confere() {
    local id="$1" criterio="$2" medido="$3"; shift 3
    TOTAL=$(( TOTAL + 1 ))
    if test "$@"; then APROVADOS=$(( APROVADOS + 1 )); r="APROVADO "; else r="REPROVADO"; fi
    printf '   [%s] %-14s %s\n               medido: %s\n' "$r" "$id" "$criterio" "$medido" | tee -a "$RESULTADOS"
}

# ambiente "<FAULT_...=v ...>": as três dependências recriadas só com essas falhas (estoque cheio)
# e o IMDTravel reiniciado, exatamente como o passo 1 do cenario.sh.
ambiente() {
    info "ambiente: ${1:-sem falhas} (dependências recriadas, IMDTravel reiniciado)"
    # shellcheck disable=SC2086
    env $1 docker compose up -d --force-recreate --wait airlineshub exchange fidelity >/dev/null 2>&1 \
        || { info "as dependências não subiram"; return 1; }
    docker compose restart imdtravel >/dev/null 2>&1
    docker compose up -d --no-deps --wait imdtravel >/dev/null 2>&1
}
# desliga <svc...>: recria só esses serviços sem falha; o IMDTravel NÃO é reiniciado.
desliga() { docker compose up -d --wait "$@" >/dev/null 2>&1; info "falha desligada em $* às $(agora_utc) (IMDTravel não reiniciado)"; }
espera_outbox() { local i; for i in $(seq 1 "${1:-240}"); do [ "$(pendentes)" = 0 ] && return 0; sleep 0.5; done; return 1; }

# Uma compra; imprime uma linha JSON {cid, voo, dia, status, t, corpo}.
compra_json() {
    local tmp r corpo; tmp="$(mktemp)"
    r="$(curl -s --max-time 60 -o "$tmp" -w '%{http_code} %{time_total}' -X POST "$IMDTRAVEL/buyTicket" \
        -H 'Content-Type: application/json' -H "X-Correlation-Id: $4" \
        -d "{\"flight\":\"$1\",\"day\":\"$2\",\"user\":\"$3\"}")"
    corpo="$(jq -c . "$tmp" 2>/dev/null)"; [ -n "$corpo" ] || corpo=null
    jq -nc --arg cid "$4" --arg voo "$1" --arg dia "$2" --arg st "${r% *}" --arg t "${r#* }" --argjson c "$corpo" \
        '{cid: $cid, voo: $voo, dia: $dia, status: ($st|tonumber), t: ($t|tonumber), corpo: $c}'
    rm -f "$tmp"
}
dia() { echo "2026-12-0$(( ($1 - 1) % 7 + 1 ))"; }

# rajada <cenário> <n> <voo>: n compras do usuário do cenário, uma por segundo, alternando os 7 dias.
rajada() {
    local cen="$1" n="$2" voo="$3" tmp i; tmp="$(mktemp -d)"
    for i in $(seq 1 "$n"); do
        ( compra_json "$voo" "$(dia "$i")" "${USR[$cen]}" "${USR[$cen]}-$i" > "$tmp/$i" ) &
        [ "$i" -lt "$n" ] && sleep 1
    done
    wait
    for i in $(seq 1 "$n"); do cat "$tmp/$i"; done >> "$OUT/$cen.jsonl"
    rm -rf "$tmp"
    jq -r '"\(.cid|split("-")|last)\t\(.status)\t\(.t)s\t\(.corpo | if . == null then "" else ({transactionId, rate, degradations, detail} | with_entries(select(.value != null)) | tostring) end)"' \
        "$OUT/$cen.jsonl" | tail -n "$n" | sed 's/^/      /'
}
# Assentos livres de um voo nos 7 dias (leituras em paralelo; cid "-leitura" não entra nas contagens).
estoque() {
    local voo="$1" cid="$2" tmp d; tmp="$(mktemp -d)"
    for d in 1 2 3 4 5 6 7; do
        docker compose exec -T airlineshub curl -s --max-time 30 -H "X-Correlation-Id: $cid-leitura" \
            "http://localhost:8080/flight?flight=$voo&day=2026-12-0$d" | jq -r '.seatsAvailable // 0' > "$tmp/$d" &
    done
    wait; cat "$tmp"/* | awk '{s+=$1} END {print s}'; rm -rf "$tmp"
}
# Fecha um cenário: vendas do usuário, estoque depois, logs da execução.
fecha() {
    local cen="$1" voo="$2"
    curl -s "$IMDTRAVEL/sales" | jq -c --arg u "${USR[$cen]}" '[.[] | select(.user == $u)]' > "$OUT/$cen.sales.json"
    echo "$(estoque "$voo" "${USR[$cen]}")" > "$OUT/$cen.estoque-depois"
    guarda_logs "$cen"; junta_logs "$cen"
}
# Recriar uma dependência apaga os logs do container antigo: por isso os logs são guardados antes de
# cada "desliga" e de novo no fim; junta_logs descarta as linhas repetidas e ordena pelo ts.
guarda_logs() {
    logs_json "${T0[$1]}" imdtravel airlineshub exchange fidelity \
        | jq -c --arg u "${USR[$1]}" "$FILTRO_EVENTOS" >> "$OUT/logs/$1.parcial"
}
junta_logs() { jq -s -c 'unique | sort_by(.ts)[]' "$OUT/logs/$1.parcial" > "$OUT/logs/$1.log"; rm -f "$OUT/logs/$1.parcial"; }
abre() {
    local cen="$1" voo="$2"; USR[$cen]="$EXEC-$cen"; T0[$cen]="$(agora_utc)"; : > "$OUT/$cen.jsonl"
    titulo "Cenário $cen (usuário ${USR[$cen]})"
}
declare -A USR T0

# ---------------------------------------------------------------------------------------------
# Cenários (cada um roda no máximo uma vez por execução)
# ---------------------------------------------------------------------------------------------
roda() { [ -n "${FEITO[$1]:-}" ] && return; FEITO[$1]=1; "cen_$1"; }

cen_normal() {   # sem falha; uma compra em cada dia do IMD100 (também aquece o cache de preço)
    abre normal IMD100; ambiente ""
    echo "$(estoque IMD100 "${USR[normal]}")" > "$OUT/normal.estoque-antes"
    rajada normal 7 IMD100; fecha normal IMD100
}
cen_tempo18() {  # tempo p=1 ttl 8 com o cache do IMD100 aquecido pelo cenário normal
    roda normal
    abre tempo18 IMD100; ambiente "FAULT_FLIGHT_P=1 FAULT_FLIGHT_TTL_SEC=8"
    rajada tempo18 10 IMD100; fecha tempo18 IMD100
}
cen_omissao() {  # omissão p=1 ttl 5, 15 compras
    abre omissao IMD200; ambiente "FAULT_SELL_P=1 FAULT_SELL_TTL_SEC=5"
    echo "$(estoque IMD200 "${USR[omissao]}")" > "$OUT/omissao.estoque-antes"
    rajada omissao 15 IMD200; sleep 6; fecha omissao IMD200   # 6 s: fim da janela de omissão
}
cen_crash() {    # crash p=1 ttl 10, 8 compras; depois desliga a falha e espera o outbox esvaziar
    abre crash IMD300; ambiente "FAULT_BONUS_P=1 FAULT_BONUS_TTL_SEC=10"
    rajada crash 8 IMD300
    info "health com a falha: $(health)"
    guarda_logs crash; desliga fidelity; espera_outbox 300 || info "o outbox não esvaziou em 150 s"
    pontos_por_cid "${USR[crash]}" > "$OUT/crash.pontos.json"; fecha crash IMD300
}
cen_resposta1() {   # resposta p=1 ttl 0, 20 compras
    abre resposta1 IMD100; ambiente "FAULT_CONVERT_P=1 FAULT_CONVERT_TTL_SEC=0"
    rajada resposta1 20 IMD100; fecha resposta1 IMD100
}
cen_resposta05() {  # resposta p=0.5 ttl 0, 20 compras
    abre resposta05 IMD200; ambiente "FAULT_CONVERT_P=0.5 FAULT_CONVERT_TTL_SEC=0"
    rajada resposta05 20 IMD200; fecha resposta05 IMD200
}
# pausa de 30 s: 30 compras com a dependência congelada, unpause, espera 15 s e o outbox esvaziar.
pausa() {
    local svc="$1" voo="$2" cen="pausa-$1"
    roda normal
    abre "$cen" "$voo"; ambiente ""
    echo "$(estoque "$voo" "${USR[$cen]}")" > "$OUT/$cen.estoque-antes"
    docker compose pause "$svc" >/dev/null 2>&1; info "$svc pausado às $(agora_utc)"
    rajada "$cen" 30 "$voo"
    docker compose unpause "$svc" >/dev/null 2>&1; info "$svc despausado às $(agora_utc)"
    sleep 15; espera_outbox 240 || info "o outbox não esvaziou"
    pontos_por_cid "${USR[$cen]}" > "$OUT/$cen.pontos.json"; fecha "$cen" "$voo"
}
cen_pausa-airlineshub() { pausa airlineshub IMD100; }
cen_pausa-exchange()    { pausa exchange IMD200; }
cen_pausa-fidelity()    { pausa fidelity IMD300; }
cen_reinicio() {   # pendências de bônus sobrevivem ao reinício do IMDTravel
    abre reinicio IMD300; ambiente ""
    docker compose pause fidelity >/dev/null 2>&1; info "fidelity pausado"
    rajada reinicio 6 IMD300
    echo "$(pendentes)" > "$OUT/reinicio.pendentes-antes"
    docker compose restart imdtravel >/dev/null 2>&1; docker compose up -d --no-deps --wait imdtravel >/dev/null 2>&1
    echo "$(pendentes)" > "$OUT/reinicio.pendentes-depois"
    info "IMDTravel reiniciado com o Fidelity pausado: pendências antes $(cat "$OUT/reinicio.pendentes-antes"), depois $(cat "$OUT/reinicio.pendentes-depois")"
    docker compose unpause fidelity >/dev/null 2>&1; info "fidelity despausado"
    espera_outbox 240 || info "o outbox não esvaziou"
    pontos_por_cid "${USR[reinicio]}" > "$OUT/reinicio.pontos.json"; fecha reinicio IMD300
}
combinacao() {   # combinacao <cenário> <voo> <desligar...> -- <FAULT_*...>: 12 compras e depois desliga
    local cen="$1" voo="$2"; shift 2; local desl=(); while [ "$1" != -- ]; do desl+=("$1"); shift; done; shift
    roda normal
    abre "$cen" "$voo"; ambiente "$*"
    echo "$(estoque "$voo" "${USR[$cen]}")" > "$OUT/$cen.estoque-antes"
    rajada "$cen" 12 "$voo"; sleep 6
    echo "$(estoque "$voo" "${USR[$cen]}")" > "$OUT/$cen.estoque-depois-falha"
    guarda_logs "$cen"; desliga "${desl[@]}"; espera_outbox 300 || info "o outbox não esvaziou"
    pontos_por_cid "${USR[$cen]}" > "$OUT/$cen.pontos.json"
    curl -s "$IMDTRAVEL/sales" | jq -c --arg u "${USR[$cen]}" '[.[] | select(.user == $u)]' > "$OUT/$cen.sales.json"
    guarda_logs "$cen"; junta_logs "$cen"
}
cen_c-tempo-resposta()       { combinacao c-tempo-resposta IMD100 airlineshub exchange -- FAULT_FLIGHT_P=1 FAULT_FLIGHT_TTL_SEC=8 FAULT_CONVERT_P=1 FAULT_CONVERT_TTL_SEC=0; }
cen_c-omissao-crash()        { combinacao c-omissao-crash IMD200 airlineshub fidelity -- FAULT_SELL_P=1 FAULT_SELL_TTL_SEC=5 FAULT_BONUS_P=1 FAULT_BONUS_TTL_SEC=10; }
cen_c-tempo-resposta-crash() { combinacao c-tempo-resposta-crash IMD100 airlineshub exchange fidelity -- FAULT_FLIGHT_P=1 FAULT_FLIGHT_TTL_SEC=8 FAULT_CONVERT_P=1 FAULT_CONVERT_TTL_SEC=0 FAULT_BONUS_P=1 FAULT_BONUS_TTL_SEC=10; }

# ---------------------------------------------------------------------------------------------
# Verificações reutilizadas pelas propriedades (todas leem só as saídas gravadas do cenário)
# ---------------------------------------------------------------------------------------------
J() { jq -s -r "$2" "$OUT/$1.jsonl"; }             # consulta sobre as compras de um cenário
L() { jq -s -r "$2" "$OUT/logs/$1.log"; }          # consulta sobre os logs de um cenário

# A falha foi mesmo injetada? (eventos falha.* da dependência, fora a configuração)
falhas_injetadas() { L "$1" '[.[] | select(.svc != "imdtravel" and (.event|startswith("falha.")) and .event != "falha.configurada")] | length'; }

checa_p1() {   # P1: nenhuma resposta acima de 5000 ms e nenhuma compra sem resposta
    local cen="$1" n acima sem max
    n=$(J "$cen" 'length'); acima=$(J "$cen" "[.[] | select(.t > $LIMITE_S)] | length")
    sem=$(J "$cen" '[.[] | select(.status == 0)] | length'); max=$(J "$cen" 'map(.t) | max')
    confere "P1.$cen" "nenhuma das $n compras acima de ${LIMITE_S}000 ms (curl time_total) e nenhuma sem resposta" \
        "máx ${max} s; acima do limite: $acima; sem resposta: $sem; status: $(J "$cen" 'group_by(.status) | map("\(.[0].status)×\(length)") | join(" ")')" \
        "$(( acima + sem ))" -eq 0 -a "$n" -gt 0
}
checa_p2() {   # P2: nenhuma taxa fora de [5,0 ; 6,0] ou não numérica, nas respostas e em /sales
    local cen="$1" resp gravadas fora_r fora_s rej
    resp=$(J "$cen" '[.[] | select(.corpo.rate? != null)] | length')
    fora_r=$(J "$cen" '[.[] | select(.status == 201 or .status == 200) | .corpo.rate | select((type != "number") or . < 5.0 or . > 6.0)] | length')
    gravadas=$(jq 'length' "$OUT/$cen.sales.json")
    fora_s=$(jq '[.[] | select((.rate|type) != "number" or .rate < 5.0 or .rate > 6.0 or (.valueBRL / .valueUSD) < 5.0 or (.valueBRL / .valueUSD) > 6.0)] | length' "$OUT/$cen.sales.json")
    rej=$(L "$cen" '[.[] | select(.event == "taxa.rejeitada")] | length')
    confere "P2.$cen" "0 taxas fora de [5,0 ; 6,0] ou não numéricas nas respostas 201/200 e em /sales (taxa e valueBRL/valueUSD)" \
        "respostas com taxa: $resp, fora: $fora_r; vendas em /sales: $gravadas, fora: $fora_s; taxas rejeitadas pelo IMDTravel: $rej; corrupções injetadas: $(falhas_injetadas "$cen")" \
        "$(( fora_r + fora_s ))" -eq 0 -a "$resp" -gt 0 -a "$(falhas_injetadas "$cen")" -gt 0
}
checa_p3() {   # P3: no máximo 1 /sell por cid no AirlinesHub e assentos consumidos ≤ compras
    local cen="$1" n sells max_cid dup antes depois cons
    n=$(J "$cen" 'length')
    sells=$(L "$cen" '[.[] | select(.svc == "airlineshub" and .event == "requisicao.recebida" and .path == "/sell")] | length')
    max_cid=$(L "$cen" '[.[] | select(.svc == "airlineshub" and .event == "requisicao.recebida" and .path == "/sell")] | group_by(.cid) | map(length) | max // 0')
    dup=$(L "$cen" '[.[] | select(.svc == "airlineshub" and .event == "requisicao.recebida" and .path == "/sell")] | group_by(.cid) | map(select(length > 1)) | length')
    antes=$(cat "$OUT/$cen.estoque-antes"); depois=$(cat "$OUT/$cen.estoque-depois-falha" 2>/dev/null || cat "$OUT/$cen.estoque-depois")
    cons=$(( antes - depois ))
    confere "P3.$cen" "/sell recebidos pelo AirlinesHub por cid ≤ 1 (nenhum cid com dois) e assentos consumidos ≤ compras; /sell recebidos ≥ assentos consumidos (prova de que o log do AirlinesHub está completo)" \
        "$n compras; $sells /sell recebidos; máx por cid: $max_cid; cids com dois ou mais: $dup; assentos consumidos: $cons ($antes → $depois)" \
        "$max_cid" -le 1 -a "$dup" -eq 0 -a "$cons" -le "$n" -a "$sells" -ge "$cons"
}
checa_p4() {   # P4: forma honesta de cada resposta e nenhuma 201 sem /sell 201 no AirlinesHub
    local cen="$1" malformadas sem_sell vendas
    malformadas=$(J "$cen" '[.[] | select(
          (.status == 201 and ((.corpo.transactionId|type) != "string" or (.corpo.degradations|index("sale-unconfirmed")) != null or .corpo.degraded != ((.corpo.degradations|length) > 0)))
       or (.status == 200 and (.corpo.transactionId != null or (.corpo.degradations|index("sale-unconfirmed")) == null or .corpo.degraded != true))
       or (.status == 500 and ((.corpo.detail // "") == ""))
       or (.status | IN(201, 200, 500) | not))] | length')
    sem_sell=$(jq -n -r --slurpfile c "$OUT/$cen.jsonl" --slurpfile l "$OUT/logs/$cen.log" '
        ([$l[] | select(.svc == "airlineshub" and .event == "resposta.enviada" and .path == "/sell" and .status == 201) | .cid]) as $ok
        | [$c[] | select(.status == 201) | .cid | select(IN($ok[]) | not)] | length')
    vendas=$(jq -n -r --slurpfile c "$OUT/$cen.jsonl" --slurpfile s "$OUT/$cen.sales.json" '
        ($s[0] | map({(.correlationId): .status}) | add // {}) as $v
        | [$c[] | select((.status == 201 and $v[.cid] != "confirmed") or (.status == 200 and $v[.cid] != "unconfirmed")
                          or (.status == 500 and $v[.cid] != null))] | length')
    confere "P4.$cen" "201 com transactionId e degraded coerente; 200 sem transactionId com sale-unconfirmed; 500 com detail; nenhuma 201 sem /sell 201 no AirlinesHub; /sales confirmed/unconfirmed batendo com 201/200" \
        "status: $(J "$cen" 'group_by(.status) | map("\(.[0].status)×\(length)") | join(" ")'); degradações (201/200): $(J "$cen" '[.[] | select(.status == 201 or .status == 200) | .corpo.degradations | join("+")] | group_by(.) | map("[\(.[0])]×\(length)") | join(" ")'); malformadas: $malformadas; 201 sem /sell 201: $sem_sell; divergências com /sales: $vendas" \
        "$(( malformadas + sem_sell + vendas ))" -eq 0
}
checa_p5() {   # P5: cada 201 com exatamente 1 entrada no Fidelity; 200/500 com nenhuma; 0 duplicatas
    local cen="$1" erradas dup n201 entradas
    n201=$(J "$cen" '[.[] | select(.status == 201)] | length'); entradas=$(jq -r '.entradas // -1' "$OUT/$cen.pontos.json")
    erradas=$(jq -n -r --slurpfile c "$OUT/$cen.jsonl" --slurpfile p "$OUT/$cen.pontos.json" '
        ($p[0].porCid // {}) as $pc
        | [$c[] | select((.status == 201 and ($pc[.cid] // 0) != 1) or (.status != 201 and ($pc[.cid] // 0) != 0))] | length')
    dup=$(jq -r '.duplicados // 0' "$OUT/$cen.pontos.json")
    confere "P5.$cen" "depois da falha: cada compra 201 com exatamente 1 entrada no /points (por cid), as demais com 0; 0 cids duplicados; entradas = compras 201" \
        "$n201 compras 201 ($(J "$cen" '[.[] | select(.corpo.degradations? // [] | index("bonus-pending"))] | length') com bonus-pending); entradas: $entradas; duplicados: $dup; cids fora da regra: $erradas; pendências no fim: $(pendentes)" \
        "$(( erradas + dup ))" -eq 0 -a "$entradas" -eq "$n201"
}

# ---------------------------------------------------------------------------------------------
# Propriedades
# ---------------------------------------------------------------------------------------------
P1() {
    titulo "P1 — toda compra responde em até 5000 ms (tempo 1 8, omissão, crash, resposta, pausas de 30 s)"
    local c; for c in tempo18 omissao crash resposta1 pausa-airlineshub pausa-exchange pausa-fidelity; do roda "$c"; done
    for c in tempo18 omissao crash resposta1 pausa-airlineshub pausa-exchange pausa-fidelity; do checa_p1 "$c"; done
}
P2() {
    titulo "P2 — nenhuma taxa inválida chega à resposta ou a /sales (resposta p=1 e p=0,5, 20 compras cada)"
    roda resposta1; roda resposta05; checa_p2 resposta1; checa_p2 resposta05
}
P3() {
    titulo "P3 — no máximo um assento por compra (omissão p=1, 15 compras)"
    roda omissao; checa_p3 omissao
}
P4() {
    titulo "P4 — resposta honesta (normal, omissão, crash)"
    roda normal; roda omissao; roda crash
    local nd; nd=$(J normal '[.[] | select(.status != 201 or .corpo.degraded != false or (.corpo.transactionId|type) != "string")] | length')
    confere "P4.normal.201" "normal: todas 201 com transactionId e degraded false" "$(J normal 'length') compras; fora da regra: $nd" "$nd" -eq 0
    local om; om=$(J omissao '[.[] | select(.status == 201)] | length')
    confere "P4.omissao.200" "omissão p=1: nenhuma 201 (o /sell nunca responde) e pelo menos uma 200 sale-unconfirmed sem transactionId" \
        "201: $om; 200 sale-unconfirmed: $(J omissao '[.[] | select(.status == 200 and .corpo.transactionId == null and (.corpo.degradations|index("sale-unconfirmed")))] | length'); 500: $(J omissao '[.[] | select(.status == 500)] | length')" \
        "$om" -eq 0 -a "$(J omissao '[.[] | select(.status == 200 and .corpo.transactionId == null and (.corpo.degradations|index("sale-unconfirmed")))] | length')" -gt 0
    local cr; cr=$(J crash '[.[] | select(.status != 201 or (.corpo.degradations|index("bonus-pending")) == null)] | length')
    confere "P4.crash.201" "crash p=1: todas 201 com bonus-pending" "$(J crash 'length') compras; fora da regra: $cr" "$cr" -eq 0
    checa_p4 normal; checa_p4 omissao; checa_p4 crash
}
P5() {
    titulo "P5 — bônus exatamente uma vez (crash p=1 desligado depois, pausa de 30 s do Fidelity, reinício com pendências)"
    roda crash; roda pausa-fidelity; roda reinicio
    checa_p5 crash; checa_p5 pausa-fidelity
    local a d; a=$(cat "$OUT/reinicio.pendentes-antes"); d=$(cat "$OUT/reinicio.pendentes-depois")
    confere "P5.reinicio.outbox" "as pendências gravadas antes do reinício do IMDTravel continuam lá depois dele (outbox persistente)" \
        "pendências antes: $a; depois: $d; recarregadas no log: $(L reinicio '[.[] | select(.event == "bonus.pendencias_recarregadas") | .pendencias] | last // "nenhuma"')" \
        "$a" -gt 0 -a "$d" -ge "$a"
    checa_p5 reinicio
}
P6() {
    titulo "P6 — compra possível com dado guardado (tempo 1 8 com cache aquecido, resposta p=1), dentro da idade máxima"
    roda tempo18; roda resposta1
    local idade_voo idade_taxa fv ft
    idade_voo=$(docker compose exec -T imdtravel printenv FLIGHT_CACHE_MAX_AGE_SEC | tr -d '\r')
    idade_taxa=$(docker compose exec -T imdtravel printenv RATE_MAX_AGE_SEC | tr -d '\r')
    fv=$(J tempo18 '[.[] | select(.status != 201 or (.corpo.degradations|index("flight-cached")) == null)] | length')
    confere "P6.tempo18" "tempo 1 8: todas 201 com flight-cached" "$(J tempo18 'length') compras; fora da regra: $fv" "$fv" -eq 0
    ft=$(J resposta1 '[.[] | select(.status != 201 or (.corpo.degradations|index("rate-cached")) == null)] | length')
    confere "P6.resposta1" "resposta p=1: todas 201 com rate-cached" "$(J resposta1 'length') compras; fora da regra: $ft" "$ft" -eq 0
    local mv mt nv nt
    mv=$(L tempo18 '[.[] | select(.event == "voo.cache_usado") | .idadeSec] | max // -1'); nv=$(L tempo18 '[.[] | select(.event == "voo.cache_usado")] | length')
    mt=$(L resposta1 '[.[] | select(.event == "taxa.cache_usada") | .idadeSec] | max // -1'); nt=$(L resposta1 '[.[] | select(.event == "taxa.cache_usada")] | length')
    confere "P6.idade" "idade usada (voo.cache_usado / taxa.cache_usada) ≤ idade máxima declarada (FLIGHT_CACHE_MAX_AGE_SEC / RATE_MAX_AGE_SEC)" \
        "voo: $nv usos, idade máx $mv s ≤ $idade_voo s; taxa: $nt usos, idade máx $mt s ≤ $idade_taxa s" \
        "$nv" -gt 0 -a "$nt" -gt 0 -a "$mv" -le "$idade_voo" -a "$mt" -le "$idade_taxa"
}
P7() {
    titulo "P7 — falha persistente: disjuntor corta as chamadas, responde rápido e volta sozinho (persistente.sh, 15 compras)"
    local falha svc caminho disj aberto depois intervalo
    local open_ms; open_ms=$(docker compose exec -T imdtravel printenv CB_OPEN_MS | tr -d '\r')
    local open_f;  open_f=$(docker compose exec -T imdtravel printenv CB_FIDELITY_OPEN_MS | tr -d '\r')
    local refresh; refresh=$(docker compose exec -T imdtravel printenv RATE_REFRESH_SEC | tr -d '\r')
    # Passo 5 do persistente.sh: 18 compras (o voo/dia de depois tem 20 assentos), cobrindo pelo
    # menos CB_OPEN_MS + margem depois de a dependência voltar (no fidelity, uma a cada 3 s).
    for falha in tempo omissao resposta crash; do
        case "$falha" in
            tempo)    svc=airlineshub; caminho=/flight;  disj=airlineshub-flight; aberto=$open_ms; depois=18; intervalo=1 ;;
            omissao)  svc=airlineshub; caminho=/sell;    disj=airlineshub-sell;   aberto=$open_ms; depois=18; intervalo=1 ;;
            resposta) svc=exchange;    caminho=/convert; disj=exchange;           aberto=$open_ms; depois=18; intervalo=1 ;;
            crash)    svc=fidelity;    caminho=crashes;  disj=fidelity;           aberto=$open_f;  depois=18; intervalo=3 ;;
        esac
        local nome="p7-$falha" txt="$OUT/p7-$falha.txt"
        info "persistente.sh $falha (OBS_S=30, DEPOIS=$depois, INTERVALO_DEPOIS=$intervalo)"
        NOME="$nome" OBS_S=30 DEPOIS="$depois" INTERVALO_DEPOIS="$intervalo" OUT="$OUT" \
            tests/parte2/scripts/persistente.sh "$falha" > /dev/null 2>&1
        local cont recebidas compras=15 seg sem_disj extra=""
        cont="$(grep -m1 "^$svc: {" "$txt" | sed "s/^$svc: //")"
        # O caminho vai sem a barra: no Git Bash, um argumento "/flight" viraria um caminho do Windows.
        if [ "$caminho" = crashes ]; then recebidas=$(echo "$cont" | jq -r '.crashes // 0')
        else recebidas=$(echo "$cont" | jq -r --arg p "${caminho#/}" '.porCaminho["/" + $p] // 0'); fi
        # Sem disjuntor, o IMDTravel faria no mínimo 1 chamada por compra (no /convert, mais 1 por refresh).
        seg=$(echo "$cont" | jq -r '.segundos // 0'); sem_disj=$compras
        if [ "$caminho" = /convert ]; then sem_disj=$(( compras + seg / refresh )); extra=" + $(( seg / refresh )) refreshes de ${refresh} s em ${seg} s"; fi
        confere "P7.$falha.cortou" "$svc $caminho recebidos da 1ª compra até 30 s depois da última ≤ metade do mínimo sem disjuntor ($compras compras$extra = $sem_disj; sem contar novas tentativas)" \
            "$caminho: $recebidas (contagem: $(echo "$cont" | jq -c '{segundos, requisicoes, porMinuto, porCaminho, crashes}'))" \
            "${recebidas:-99}" -le $(( sem_disj / 2 ))
        local lentas recusadas
        recusadas=$(jq -s -r --arg d "$disj" '[.[] | select(.event == "disjuntor.chamada_recusada" and .disjuntor == $d and .cid != null) | .cid] | unique | length' "$OUT/logs/$nome.log")
        lentas=$(jq -s -r --arg d "$disj" --argjson lim "$RAPIDA_MS" '
            ([.[] | select(.event == "disjuntor.chamada_recusada" and .disjuntor == $d and .cid != null) | .cid] | unique) as $r
            | [.[] | select(.svc == "imdtravel" and .event == "resposta.enviada" and .path == "/buyTicket" and (.cid | IN($r[])) and .ms > $lim)] | length' "$OUT/logs/$nome.log")
        confere "P7.$falha.rapida" "compras recusadas pelo disjuntor $disj respondem em ≤ $RAPIDA_MS ms" \
            "compras recusadas: $recusadas; acima de $RAPIDA_MS ms: $lentas; ms dessas compras: $(jq -s -r --arg d "$disj" '([.[] | select(.event == "disjuntor.chamada_recusada" and .disjuntor == $d and .cid != null) | .cid] | unique) as $r | [.[] | select(.svc == "imdtravel" and .event == "resposta.enviada" and .path == "/buyTicket" and (.cid | IN($r[]))) | .ms] | "mín \(min) máx \(max)"' "$OUT/logs/$nome.log")" \
            "$recusadas" -gt 0 -a "$lentas" -eq 0
        # Volta ao normal: a partir de que compra do passo 5 todas são 201 sem degradação.
        local up toff linhas k tk volta uptime
        up=$(grep -o 'sem falha às [0-9T:.-]*Z' "$txt" | awk '{print $4}'); toff=$(grep -o 'pedido às [0-9T:.-]*Z' "$txt" | awk '{print $3}')
        linhas=$(sed -n '/^== 5\./,/^(tempo contado/p' "$txt" | grep -E '^[0-9]+ +\+')
        # Cada linha: "i +t.ts  status tempo corpo"; k = compra a partir da qual todas são 201 sem degradação.
        k=$(echo "$linhas" | awk '{ l = $0; sub(/^[0-9]+ +\+ */, "", l); split(l, f, " +"); if (!(f[2] == "201" && f[4] == "{\"degradations\":[]}")) k = NR + 1 } END { print (k ? k : 1) }')
        tk=$(echo "$linhas" | awk -v k="$k" 'NR == k { l = $0; sub(/^[0-9]+ +\+ */, "", l); split(l, f, " +"); sub(/s$/, "", f[1]); print f[1] }')
        uptime=$(grep '^health final:' "$txt" | sed 's/^health final: //' | jq -r '.uptimeS')
        if [ -n "$tk" ] && [ -n "$up" ]; then
            volta=$(awk -v tk="$tk" -v up="$(date -d "$up" +%s.%N)" -v off="$(date -d "$toff" +%s.%N)" 'BEGIN { v = off + tk - up; printf "%.1f", (v < 0 ? 0 : v) }')
        else volta=999; fi
        local desde_up; desde_up=$(( $(date +%s) - $(date -d "$up" +%s) ))
        confere "P7.$falha.voltou" "sem reiniciar o IMDTravel, as compras voltam a 201 sem degradação em até CB_OPEN_MS (${aberto} ms) + ${MARGEM_VOLTA_S} s depois de $svc voltar, e continuam assim" \
            "1ª compra normal: nº $k de $depois (+${tk:-?} s do pedido; $volta s depois de $svc voltar às ${up:11:12}); IMDTravel no ar há $uptime s (falha desligada há $desde_up s)" \
            "$(awk -v v="$volta" -v lim="$(( aberto / 1000 + MARGEM_VOLTA_S ))" 'BEGIN { print (v <= lim) ? 0 : 1 }')" -eq 0 -a "${uptime:-0}" -gt "$desde_up" -a "$k" -le "$(( depois - 2 ))"
    done
}
C() {
    titulo "Combinações — P1, P2, P3, P4 e P5 com várias falhas ao mesmo tempo (12 compras cada)"
    local c
    for c in c-tempo-resposta c-omissao-crash c-tempo-resposta-crash; do roda "$c"; done
    for c in c-tempo-resposta c-omissao-crash c-tempo-resposta-crash; do
        checa_p1 "$c"
        if [ "$c" != c-omissao-crash ]; then checa_p2 "$c"; fi
        checa_p3 "$c"; checa_p4 "$c"; checa_p5 "$c"
    done
}

# ---------------------------------------------------------------------------------------------
PEDIDAS=("$@"); [ ${#PEDIDAS[@]} -eq 0 ] && PEDIDAS=(P1 P2 P3 P4 P5 P6 P7 C)
for p in "${PEDIDAS[@]}"; do case "$p" in P[1-7]|C) ;; *) echo "propriedade desconhecida: $p (use P1..P7 ou C)" >&2; exit 2 ;; esac; done
INICIO_S=$(date +%s)
{
echo "# testes-propriedades.sh ${PEDIDAS[*]}  (execução $EXEC, saídas em ${OUT#$RAIZ/})"
cabecalho
echo "# IMDTravel parâmetros: $(docker compose exec -T imdtravel printenv | tr -d '\r' | grep -E '^(PURCHASE_DEADLINE_MS|CB_|RATE_MAX_AGE_SEC|FLIGHT_CACHE_MAX_AGE_SEC)' | sort | tr '\n' ' ')"
for p in "${PEDIDAS[@]}"; do "$p"; done
# Deixa o ambiente como o encontrou: dependências sem falha e nada pausado.
docker compose unpause airlineshub exchange fidelity >/dev/null 2>&1
ambiente "" >/dev/null
DUR=$(( $(date +%s) - INICIO_S ))
titulo "Resumo"
grep -E '^\s+\[' "$RESULTADOS" | sed 's/^ *//' | awk '{print "   " $0}' | cut -c1-120
echo
echo "   $APROVADOS de $TOTAL aprovados   (tempo total: $(( DUR / 60 )) min $(( DUR % 60 )) s)"
} 2>&1 | tee "$OUT/testes-propriedades.txt"
grep -q 'REPROVADO' "$RESULTADOS" && exit 1
[ -s "$RESULTADOS" ] || exit 1
exit 0
