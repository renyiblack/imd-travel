#!/usr/bin/env bash
# Funções comuns aos scripts de medição da Parte 2. Uso: source "$(dirname "$0")/comum.sh"
# Requer: docker compose, curl, jq. Roda a partir de qualquer pasta (vai para a raiz do repositório).

set -u
ESTE="$(cd "$(dirname "$0")" && pwd)/$(basename "$0")"   # o script que chamou (para a ajuda)
RAIZ="$(cd "$(dirname "${BASH_SOURCE[0]}")/../../.." && pwd)"
cd "$RAIZ"
IMDTRAVEL="${IMDTRAVEL:-http://localhost:${IMDTRAVEL_HOST_PORT:-8080}}"
OUT="${OUT:-$RAIZ/tests/parte2-dev/saidas}"
mkdir -p "$OUT/logs"

agora_utc() { date -u +%Y-%m-%dT%H:%M:%S.%3NZ; }
sem_cor()   { sed 's/\x1b\[[0-9;]*m//g'; }
health()    { curl -s --max-time 5 "$IMDTRAVEL/health"; }
pendentes() { health | jq -r '.bonusPendentes // 0'; }

# Serviço que sofre cada falha do cenario.sh.
servico_da_falha() {
    case "$1" in
        tempo|omissao) echo airlineshub ;;
        resposta) echo exchange ;;
        crash) echo fidelity ;;
        *) echo "" ;;
    esac
}

# Linhas JSON dos logs de serviços, desde um instante (UTC).
logs_json() { local desde="$1"; shift; docker compose logs --no-log-prefix --since "$desde" "$@" 2>/dev/null | jq -cR 'fromjson? // empty'; }

# Cabeçalho comum: commit, imagens, FAULT_* e disjuntores em vigor.
cabecalho() {
    echo "# Commit: $(git rev-parse --short HEAD)  Início (UTC): $(agora_utc)"
    echo "# IMDTravel: $(docker inspect --format '{{.Config.Image}} {{.Image}}' "$(docker compose ps -q imdtravel)" | cut -c1-60)"
    echo "# IMDTravel env: $(docker compose exec -T imdtravel printenv | tr -d '\r' | grep -E '^CB_ENABLED=' | tr '\n' ' ')"
    for s in airlineshub exchange fidelity; do
        echo "# $s: $(docker compose exec -T "$s" printenv 2>/dev/null | tr -d '\r' | grep '^FAULT_.*_P=' | tr '\n' ' ')"
    done
}

# Uma compra; imprime "status tempo corpo-compacto". Uso: comprar <voo> <dia> <user> <cid>
comprar() {
    local tmp; tmp="$(mktemp)"
    local r; r="$(curl -s --max-time 60 -o "$tmp" -w '%{http_code} %{time_total}' -X POST "$IMDTRAVEL/buyTicket" \
        -H 'Content-Type: application/json' -H "X-Correlation-Id: $4" \
        -d "{\"flight\":\"$1\",\"day\":\"$2\",\"user\":\"$3\"}")"
    echo "$r $(jq -c '{degradations, detail} | with_entries(select(.value != null))' "$tmp" 2>/dev/null)"
    rm -f "$tmp"
}

# Entradas do Fidelity de um usuário, contadas por cid.
pontos_por_cid() {
    docker compose exec -T imdtravel curl -s --max-time 5 "http://fidelity:8080/points?user=$1" \
      | jq -c '{user, totalPoints, entradas: (.entries|length), porCid: ((.entries|group_by(.cid)|map({(.[0].cid): length})|add) // {}), duplicados: ([.entries|group_by(.cid)[]|select(length>1)]|length)}'
}

# Filtro jq dos eventos que interessam nas evidências (sem regex, para não depender de barras):
# falha.*, resposta.omitida, disjuntor.*, bonus.*, taxa.*, voo.* e tudo que tem o cid da execução ($u).
FILTRO_EVENTOS='select((.event as $e | ["falha.","disjuntor.","bonus.","taxa.","voo."] | any(. as $p | $e | startswith($p))) or .event=="resposta.omitida" or ((.cid//"") | startswith($u)))'
