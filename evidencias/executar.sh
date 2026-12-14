#!/usr/bin/env bash
# executar.sh — Parte 3: uma execução de uma versão do IMDTravel com as quatro falhas ligadas.
#
# Uso:
#   ./evidencias/executar.sh <BASELINE|FAULT-TOLERANT> [pasta-de-saida]
#
# O mesmo procedimento para as duas versões; trocar de versão é só trocar o argumento:
#   1. extrai o código da tag com `git archive` (a árvore de trabalho e as tags não mudam);
#   2. `docker compose down -v` (estado limpo: dependências recriadas, volume de vendas vazio);
#   3. sobe a versão com o docker-compose.yml DA PRÓPRIA TAG + evidencias/compose.falhas.yml
#      (mesmas imagens de dependência `parte2` e as mesmas FAULT_* de evidencias/falhas.env);
#   4. dispara COMPRAS compras, uma a cada INTERVALO_MS, sem esperar a anterior, em rodízio
#      pelos pares (voo, dia) do catálogo, um usuário novo por execução;
#   5. consulta GET /status a cada STATUS_A_CADA_S durante a carga e o assentamento;
#   6. espera ASSENTAMENTO_S com as falhas ainda ligadas (recriar o Fidelity apagaria os pontos);
#   7. coleta /sales, /points, o estoque, o último /status e os logs JSON dos 4 serviços;
#   8. `docker compose down -v` e calcula as métricas (evidencias/medir.sh).
#
# Pasta de saída padrão: evidencias/saidas/<AAAA-MM-DD>/<versao>-<n>/
# As duas versões podem rodar ao mesmo tempo, em dois terminais: cada uma tem o seu projeto
# compose (containers, rede e volume próprios) e a sua porta. A mesma versão, não: a segunda
# execução derrubaria a primeira no passo 2 (use outro P3_PROJETO e outra P3_PORTA).
# Variáveis opcionais: FALHAS_ENV (outro arquivo de parâmetros),
#                      P3_PORTA (padrão 8080 na BASELINE e 8081 na FAULT-TOLERANT),
#                      P3_PROJETO (projeto compose, padrão p3-baseline ou p3-fault-tolerant).
# Requer: git, docker compose v2, curl, jq, GNU date (Linux ou Git Bash no Windows).

set -u

ESTE_DIR="$(cd "$(dirname "$0")" && pwd)"
RAIZ="$(git -C "$ESTE_DIR" rev-parse --show-toplevel)"
uso() { sed -n '2,26p' "$0" | sed 's/^# \{0,1\}//'; exit "${1:-0}"; }

for dep in git docker curl jq; do
    command -v "$dep" >/dev/null 2>&1 || { echo "falta o comando: $dep" >&2; exit 2; }
done

VERSAO="${1:-}"
case "$VERSAO" in
    BASELINE)       PORTA_PADRAO=8080 ;;
    FAULT-TOLERANT) PORTA_PADRAO=8081 ;;
    -h|--help) uso 0 ;;
    *) echo "versão desconhecida: '$VERSAO' (use BASELINE ou FAULT-TOLERANT)" >&2; uso 2 ;;
esac
git -C "$RAIZ" rev-parse --verify --quiet "refs/tags/$VERSAO^{commit}" >/dev/null \
    || { echo "a tag $VERSAO não existe neste clone (git fetch --tags)" >&2; exit 2; }
ROTULO="$(echo "$VERSAO" | tr 'A-Z' 'a-z')"

# No Git Bash, os caminhos vão para o docker.exe já no formato do Windows (e o MSYS não os converte de novo).
nativo() { if command -v cygpath >/dev/null 2>&1; then cygpath -m "$1"; else echo "$1"; fi; }

FALHAS_ENV="${FALHAS_ENV:-$ESTE_DIR/falhas.env}"
OVERRIDE="$ESTE_DIR/compose.falhas.yml"
PROJETO="${P3_PROJETO:-p3-$ROTULO}"
PORTA="${P3_PORTA:-$PORTA_PADRAO}"
IMD="http://localhost:$PORTA"

# --- pasta de saída --------------------------------------------------------------------------
if [ -n "${2:-}" ]; then
    SAIDA="$2"
else
    base="$ESTE_DIR/saidas/$(date +%F)"
    n=1; while [ -e "$base/$ROTULO-$n" ]; do n=$(( n + 1 )); done
    SAIDA="$base/$ROTULO-$n"
fi
mkdir -p "$SAIDA/logs" || exit 1
SAIDA="$(cd "$SAIDA" && pwd)"
exec > >(tee "$SAIDA/saida.txt") 2>&1

agora_ms()  { date +%s%3N; }
agora_iso() { date -u +%Y-%m-%dT%H:%M:%S.%3NZ; }
titulo()    { printf '\n== %s\n' "$*"; }
linha()     { printf '   %s\n' "$*"; }

# --- 1: código da tag --------------------------------------------------------------------------
SRC="$(mktemp -d)"
git -C "$RAIZ" archive --format=tar "$VERSAO" | tar -x -C "$SRC" || { echo "git archive falhou" >&2; exit 1; }

# Nenhuma variável herdada do terminal muda a execução: só valem a tag e o falhas.env.
for v in $(cat "$SRC/docker-compose.yml" "$OVERRIDE" | grep -o '\${[A-Z_][A-Z0-9_]*' | tr -d '${' | sort -u) \
         $(env | grep -o '^\(FAULT_[A-Z_]*\|COMPOSE_[A-Z_]*\|IMAGE_TAG\)='| tr -d '='); do
    unset "$v"
done
set -a
# shellcheck disable=SC1090
. <(tr -d '\r' < "$FALHAS_ENV")
set +a
export IMDTRAVEL_HOST_PORT="$PORTA"

DC() {
    MSYS_NO_PATHCONV=1 docker compose -p "$PROJETO" --project-directory "$(nativo "$SRC")" \
        -f "$(nativo "$SRC/docker-compose.yml")" -f "$(nativo "$OVERRIDE")" \
        --env-file "$(nativo "$FALHAS_ENV")" "$@"
}

POLLER=""
limpar() {
    [ -n "$POLLER" ] && { touch "$SRC/parar"; wait "$POLLER" 2>/dev/null; POLLER=""; }
    if [ "${MANTER:-0}" != "1" ]; then DC down -v --remove-orphans >/dev/null 2>&1; fi
    rm -rf "$SRC"
}
trap 'echo; echo "interrompido"; limpar; exit 130' INT TERM

titulo "Parte 3 — execução da $VERSAO com as quatro falhas ligadas"
linha "tag $VERSAO"
linha "saída em $SAIDA"
linha "projeto compose $PROJETO, em $IMD"
linha "falhas: flight p=$FAULT_FLIGHT_P ttl=$FAULT_FLIGHT_TTL_SEC · sell p=$FAULT_SELL_P ttl=$FAULT_SELL_TTL_SEC · convert p=$FAULT_CONVERT_P ttl=$FAULT_CONVERT_TTL_SEC · bonus p=$FAULT_BONUS_P ttl=$FAULT_BONUS_TTL_SEC"
linha "carga: $COMPRAS compras, uma a cada $INTERVALO_MS ms; assentamento $ASSENTAMENTO_S s; curl --max-time $MAX_TIME_S"

# --- 2 e 3: estado limpo e subida ----------------------------------------------------------------
titulo "Estado limpo (down -v) e subida (up --build --wait)"
DC down -v --remove-orphans >/dev/null 2>&1
t=$(agora_ms)
if ! DC up -d --build --wait > "$SAIDA/up.log" 2>&1; then
    echo "a subida falhou; veja $SAIDA/up.log" >&2; tail -20 "$SAIDA/up.log" >&2; limpar; exit 1
fi
linha "pronto em $(( ($(agora_ms) - t) / 1000 )) s"

CATALOGO="$(DC exec -T airlineshub printenv CATALOG_FLIGHTS CATALOG_START_DATE CATALOG_DAYS CATALOG_SEATS | tr -d '\r')"
VOOS="$(echo "$CATALOGO" | sed -n 1p | tr ',' ' ')"
DIA0="$(echo "$CATALOGO" | sed -n 2p)"
NDIAS="$(echo "$CATALOGO" | sed -n 3p)"
ASSENTOS="$(echo "$CATALOGO" | sed -n 4p)"
PARES=()
for v in $VOOS; do
    k=0; while [ "$k" -lt "$NDIAS" ]; do PARES+=("$v $(date -u -d "$DIA0 +$k day" +%F)"); k=$(( k + 1 )); done
done
NPARES=${#PARES[@]}

EXEC="$(date +%s)"
USUARIO="p3${EXEC}"
PREFIXO="p3${EXEC}"

# --- cabeçalho: o que estava de fato em execução --------------------------------------------
titulo "Ambiente"
{
    for s in airlineshub exchange fidelity imdtravel; do
        img="$(docker inspect --format '{{.Config.Image}} {{.Image}}' "$(DC ps -q "$s")")"
        echo "imagem $s: $img"
    done
    for s in airlineshub exchange fidelity; do
        echo "env $s: $(DC exec -T "$s" printenv | tr -d '\r' | grep '^FAULT_' | sort | tr '\n' ' ')"
    done
    echo "catálogo: $NPARES pares ($VOOS × $NDIAS dias desde $DIA0), $ASSENTOS assentos cada"
    echo "máquina: $(docker info --format '{{.OperatingSystem}} · kernel {{.KernelVersion}} · {{.NCPU}} CPUs · {{.MemTotal}} bytes · Docker {{.ServerVersion}}') · host $(uname -srm)"
} | tee "$SAIDA/ambiente.txt" | sed 's/^/   /'

# --- 5: /status em segundo plano ----------------------------------------------------------------
: > "$SAIDA/status.jsonl"
(
    while [ ! -f "$SRC/parar" ]; do
        ts="$(agora_iso)"
        r="$(curl -s --max-time 2 -w '\n%{http_code}' "$IMD/status")"
        code="${r##*$'\n'}"; corpo="${r%$'\n'*}"
        jq -cn --arg ts "$ts" --arg http "$code" --arg corpo "$corpo" \
            '{ts:$ts, http:$http, corpo:($corpo|fromjson? // $corpo)}' >> "$SAIDA/status.jsonl"
        sleep "$STATUS_A_CADA_S"
    done
) &
POLLER=$!

# --- 4: as compras ------------------------------------------------------------------------------
mkdir -p "$SRC/c"
comprar() {
    local i="$1" voo="$2" dia="$3" cid="${PREFIXO}-$1" t0 r
    t0="$(agora_ms)"
    r="$(curl -s --max-time "$MAX_TIME_S" -o "$SRC/c/$i.corpo" -w '%{http_code} %{time_total}' \
        -X POST "$IMD/buyTicket" -H 'Content-Type: application/json' -H "X-Correlation-Id: $cid" \
        -d "{\"flight\":\"$voo\",\"day\":\"$dia\",\"user\":\"$USUARIO\"}")"
    [ -f "$SRC/c/$i.corpo" ] || : > "$SRC/c/$i.corpo"
    jq -cn --argjson i "$i" --arg cid "$cid" --arg flight "$voo" --arg day "$dia" \
        --argjson t0 "$t0" --arg status "${r%% *}" --argjson tempo "${r##* }" \
        --rawfile corpo "$SRC/c/$i.corpo" \
        '{i:$i, cid:$cid, flight:$flight, day:$day, t0ms:$t0, status:$status, tempoS:$tempo,
          corpo:($corpo|fromjson? // $corpo)}' > "$SRC/c/$i.json"
}

titulo "Carga: $COMPRAS compras para o usuário $USUARIO (cid ${PREFIXO}-<n>)"
INICIO_CARGA="$(agora_iso)"
T0="$(agora_ms)"
i=1
while [ "$i" -le "$COMPRAS" ]; do
    alvo=$(( T0 + (i - 1) * INTERVALO_MS ))
    falta=$(( alvo - $(agora_ms) ))
    [ "$falta" -gt 0 ] && sleep "$(( falta / 1000 )).$(printf '%03d' $(( falta % 1000 )))"
    par="${PARES[$(( (i - 1) % NPARES ))]}"
    comprar "$i" ${par} &
    [ $(( i % 25 )) -eq 0 ] && linha "$i disparadas (+$(( ($(agora_ms) - T0) / 1000 )) s)"
    i=$(( i + 1 ))
done
FIM_DISPAROS="$(agora_iso)"
linha "todas disparadas em $(( ($(agora_ms) - T0) / 1000 )) s; esperando as respostas..."
for p in $(jobs -p); do [ "$p" != "$POLLER" ] && wait "$p"; done
FIM_CARGA="$(agora_iso)"
linha "última resposta em +$(( ($(agora_ms) - T0) / 1000 )) s"
for f in "$SRC"/c/*.json; do cat "$f"; echo; done | jq -c . | jq -sc 'sort_by(.i)[]' > "$SAIDA/compras.jsonl"
jq -r '.status' "$SAIDA/compras.jsonl" | sort | uniq -c | sed 's/^ */   status /'

# --- 6: assentamento ----------------------------------------------------------------------------
titulo "Assentamento: $ASSENTAMENTO_S s com as falhas ligadas"
fim=$(( $(agora_ms) + ASSENTAMENTO_S * 1000 ))
while [ "$(agora_ms)" -lt "$fim" ]; do
    resto=$(( (fim - $(agora_ms)) / 1000 ))
    pend="$(tail -1 "$SAIDA/status.jsonl" | jq -r 'if .http=="200" then "bônus pendentes: \(.corpo.bonus.pendentes)" else "GET /status → \(.http)" end' 2>/dev/null)"
    linha "faltam ${resto} s · $pend"
    falta=$(( fim - $(agora_ms) )); [ "$falta" -gt 30000 ] && falta=30000
    [ "$falta" -gt 0 ] && sleep "$(( falta / 1000 )).$(printf '%03d' $(( falta % 1000 )))"
done
FIM_ASSENTAMENTO="$(agora_iso)"
touch "$SRC/parar"; wait "$POLLER" 2>/dev/null; POLLER=""

# --- 7: coleta ----------------------------------------------------------------------------------
titulo "Coleta"
curl -s --max-time 10 "$IMD/sales" > "$SAIDA/sales.json"
linha "/sales: $(jq --arg u "$USUARIO" '[.. | objects | select(.user? == $u)] | length' "$SAIDA/sales.json" 2>/dev/null) vendas do usuário"
curl -s --max-time 5 -w '\n%{http_code}' "$IMD/status" > "$SRC/st"
jq -cn --arg ts "$(agora_iso)" --arg http "$(tail -1 "$SRC/st")" --arg corpo "$(sed '$d' "$SRC/st")" \
    '{ts:$ts, http:$http, corpo:($corpo|fromjson? // $corpo)}' > "$SAIDA/status-final.json"

# Pontos pelo container do IMDTravel (o Fidelity não tem porta no hospedeiro); se o Fidelity
# estiver numa janela de Crash, tenta de novo por até 60 s.
k=0
until DC exec -T imdtravel curl -sf --max-time 5 "http://fidelity:8080/points?user=$USUARIO" > "$SAIDA/points.json" 2>/dev/null \
        && jq -e '.entries' "$SAIDA/points.json" >/dev/null 2>&1; do
    k=$(( k + 1 )); [ "$k" -ge 30 ] && { linha "⚠ /points não respondeu"; break; }
    sleep 2
done
linha "/points: $(jq '.entries | length' "$SAIDA/points.json" 2>/dev/null) entradas"

# Estoque pelo GET /flight de dentro do AirlinesHub (pode cair numa janela de Tempo: até 30 s).
lista="$(for p in "${PARES[@]}"; do echo "$p"; done)"
DC exec -T airlineshub sh -c '
    echo "$2" | while read -r f d; do
        [ -n "$f" ] || continue
        curl -s --max-time 30 -H "X-Correlation-Id: $1-estoque" "http://localhost:8080/flight?flight=$f&day=$d"; echo
    done' _ "$PREFIXO" "$lista" | tr -d '\r' | jq -cR 'fromjson? // empty' > "$SAIDA/estoque.jsonl"
linha "estoque: $(wc -l < "$SAIDA/estoque.jsonl" | tr -d ' ') pares lidos"

for s in airlineshub exchange fidelity imdtravel; do
    DC logs --no-log-prefix --no-color "$s" 2>/dev/null | tr -d '\r' | jq -cR 'fromjson? // empty' > "$SAIDA/logs/$s.jsonl"
done
linha "logs: $(cat "$SAIDA"/logs/*.jsonl | wc -l | tr -d ' ') linhas JSON"

jq -n --arg versao "$VERSAO" --arg usuario "$USUARIO" --arg prefixo "$PREFIXO" \
    --arg inicioCarga "$INICIO_CARGA" --arg fimDisparos "$FIM_DISPAROS" --arg fimCarga "$FIM_CARGA" \
    --arg fimAssentamento "$FIM_ASSENTAMENTO" --argjson compras "$COMPRAS" --argjson intervaloMs "$INTERVALO_MS" \
    --argjson assentamentoS "$ASSENTAMENTO_S" --argjson maxTimeS "$MAX_TIME_S" --argjson assentos "$ASSENTOS" \
    --argjson pares "$NPARES" \
    --arg falhas "$(grep '^FAULT_' "$FALHAS_ENV" | tr -d '\r' | sed 's/[[:space:]]*#.*//')" \
    --arg maquina "$(sed -n 's/^máquina: //p' "$SAIDA/ambiente.txt")" \
    '{versao:$versao, usuario:$usuario, prefixo:$prefixo, inicioCarga:$inicioCarga,
      fimDisparos:$fimDisparos, fimCarga:$fimCarga, fimAssentamento:$fimAssentamento, compras:$compras,
      intervaloMs:$intervaloMs, assentamentoS:$assentamentoS, maxTimeS:$maxTimeS, assentosPorPar:$assentos,
      pares:$pares, prazoS:5, rateMin:5.0, rateMax:6.0,
      falhas:($falhas|split("\n")|map(select(.!="")|split("=")|{(.[0]):(.[1]|tonumber)})|add),
      maquina:$maquina}' > "$SAIDA/meta.json"

# --- 8: desliga e mede --------------------------------------------------------------------------
titulo "Encerrando (down -v)"
limpar
trap - INT TERM

"$ESTE_DIR/medir.sh" "$SAIDA"
