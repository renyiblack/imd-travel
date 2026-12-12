#!/usr/bin/env bash
# extrair-trechos.sh — para cada mecanismo, um trecho de log da execução em que ele agiu.
#
# Uso: ./evidencias/extrair-trechos.sh <pasta-da-execucao-FT> [pasta-de-saida]
# Saída padrão: <pasta-da-execucao>/trechos/Mxx-<nome>.txt
#
# Para cada mecanismo: o primeiro cid de compra em que o evento característico aparece e
# TODOS os eventos desse cid nos quatro serviços (o caminho da compra, como o passo 6 do
# cenario.sh), mais a resposta que o cliente recebeu. Eventos de segundo plano (refresh da
# taxa, worker do bônus, disjuntores) entram com o próprio cid. M14 é uma consulta ao /status.

set -u
D="${1:?uso: extrair-trechos.sh <pasta-da-execucao> [saida]}"
OUT="${2:-$D/trechos}"
mkdir -p "$OUT"
LOGS="$(mktemp)"
cat "$D"/logs/*.jsonl | jq -c 'del(.logger, .level)' | jq -sc 'sort_by(.ts)[]' > "$LOGS"
PRE="$(jq -r .prefixo "$D/meta.json")"

# Caminho completo de um cid (e do preenchimento que ele disparou) + a resposta ao cliente.
caminho() {
    local cid="$1"
    echo "# Todos os eventos do cid $cid (4 serviços, em ordem de tempo):"
    jq -c --arg c "$cid" 'select(.cid == $c or .cid == ($c + "-preenchimento"))' "$LOGS"
    echo
    echo "# Resposta recebida pelo cliente:"
    jq -c --arg c "$cid" 'select(.cid == $c) | {cid, status, tempoS, corpo}' "$D/compras.jsonl"
}

# Primeiro cid de compra com um evento que satisfaz o filtro jq. Prefere uma compra que
# terminou com 201 ou 200 (o mecanismo salvando a compra); senão, a primeira que houver.
primeiro_cid() {
    jq -rs --arg p "$PRE-" "
        (map(select(.event == \"compra.concluida\" or .event == \"venda.nao_confirmada\") | .cid) | unique) as \$ok
        | [ .[] | select((.cid // \"\") | startswith(\$p)) | select($1) | .cid | sub(\"-preenchimento\$\"; \"\") ]
        | (map(select(. as \$c | \$ok | index(\$c))) | first) // first // empty" "$LOGS" 2>/dev/null | tr -d '\r'
}

trecho() {  # trecho <arquivo> <título> <filtro-do-evento>
    local arq="$1" tit="$2" filtro="$3" cid
    cid="$(primeiro_cid "$filtro")"
    {
        echo "# $tit"
        echo "# Execução: $(jq -r '"\(.versao) \(.commit[0:7]) · usuário \(.usuario) · carga desde \(.inicioCarga)"' "$D/meta.json")"
        echo "# Evento característico: $filtro"
        echo "# Ocorrências na execução: $(jq -c "select($filtro)" "$LOGS" | wc -l | tr -d ' ')"
        echo
        if [ -n "$cid" ]; then caminho "$cid"; else echo "(nenhuma ocorrência nesta execução)"; fi
    } > "$OUT/$arq"
}

trecho M01-prazo-e-timeout.txt "M1 Prazo global e timeout por chamada (Watchdog; Realistic Threshold)" \
    '(.event == "chamada.timeout" and .op == "GET /flight") or .event == "prazo.esgotado" or .event == "chamada.nao_iniciada"'
# M2: um exemplo de cada tipo de falha e o que a compra fez com ele (a classificação decide).
{
    echo "# M2 Ponto único de chamada e classificação da falha (Error Containment Barrier)"
    echo "# Execução: $(jq -r '"\(.versao) \(.commit[0:7]) · usuário \(.usuario)"' "$D/meta.json")"
    echo "# Falhas classificadas na execução, por tipo (eventos com o campo tipo no IMDTravel):"
    jq -r 'select(.svc == "imdtravel" and .tipo != null) | "\(.event) \(.tipo)"' "$LOGS" | tr -d '\r' | sort | uniq -c | sed 's/^/#   /'
    echo
    for t in NAO_ENVIADA ENVIADA_SEM_RESPOSTA RESPOSTA_COM_ERRO; do
        c="$(primeiro_cid ".svc == \"imdtravel\" and .tipo == \"$t\" and (.event == \"compra.falhou\" or .event == \"bonus.pendente_registrado\" or .event == \"chamada.falhou\")")"
        echo "# $t: a primeira compra com essa classificação ($c) e a resposta que ela deu:"
        if [ -n "$c" ]; then
            jq -c --arg c "$c" --arg t "$t" 'select(.cid == $c and (.tipo == $t or .event == "venda.nao_confirmada" or .event == "compra.concluida" or (.event == "resposta.enviada" and .svc == "imdtravel")))' "$LOGS"
        else
            echo "(nenhuma nesta execução)"
        fi
        echo
    done
} > "$OUT/M02-classificacao-da-falha.txt"
trecho M03-validacao-da-taxa.txt "M3 Validação da taxa (Complete Parameter Checking)" \
    '.event == "taxa.rejeitada" and .origem == "compra"'
trecho M05-ultimo-valor-bom.txt "M5 Último valor bom da taxa (Checkpoint)" \
    '.event == "taxa.cache_usada"'
trecho M06-cache-do-voo.txt "M6 Cache do preço do voo (Checkpoint)" \
    '.event == "voo.cache_usado"'
trecho M07-preenchimento.txt "M7 Preenchimento do cache pela resposta atrasada" \
    '.event == "voo.preenchido"'
trecho M08-venda-antes-do-bonus.txt "M8 Venda gravada antes do /bonus" \
    '.event == "compra.concluida" and ((.degradations // []) | index("bonus-pending"))'
trecho M09-sell-sem-repeticao.txt "M9 /sell nunca repetido e 200 sale-unconfirmed (Limit Retries; Marked Data)" \
    '.event == "venda.nao_confirmada"'
trecho M10-degradacao-declarada.txt "M10 Degradação declarada (Marked Data)" \
    '.event == "compra.concluida" and ((.degradations // []) | length) >= 2'
trecho M11-outbox-do-bonus.txt "M11 Outbox do bônus e reenvio pelo worker (Deferrable Work; Roll-Forward)" \
    '.event == "bonus.entregue" and .origem == "reenviado"'
trecho M12-reconciliacao.txt "M12 Reconciliação pelo cid no /points (Routine Audits)" \
    '(.event == "bonus.entregue" and .origem == "reconciliado") or .event == "bonus.aguardando_assentamento"'

# M4: rejeitada na 1ª tentativa e concluída sem rate-cached (a 2ª tentativa salvou a compra).
cid="$(jq -r --arg p "$PRE-" 'select((.cid // "") | startswith($p)) | select(.event == "taxa.rejeitada" and .tentativa == 1) | .cid' "$LOGS" \
    | tr -d '\r' | while read -r c; do
        if jq -e --arg c "$c" 'select(.cid == $c and .event == "compra.concluida" and (((.degradations // []) | index("rate-cached")) | not))' "$LOGS" | grep -q .; then
            echo "$c"; break
        fi
    done)"
criterio="taxa rejeitada na tentativa 1 e compra concluída SEM rate-cached (a 2ª tentativa salvou)"
if [ -z "$cid" ]; then
    # Nenhuma 2ª tentativa salvou a compra: mostra uma 2ª tentativa que aconteceu (o mecanismo agiu).
    cid="$(primeiro_cid '.event == "taxa.rejeitada" and .tentativa == 2')"
    criterio="taxa rejeitada também na tentativa 2 (a nova tentativa aconteceu, mas não salvou; seguiu para o M5)"
fi
{
    echo "# M4 Nova tentativa do /convert (Riding Over Transients)"
    echo "# Execução: $(jq -r '"\(.versao) \(.commit[0:7]) · usuário \(.usuario)"' "$D/meta.json")"
    echo "# Ocorrências: 2ª tentativa $(jq -c 'select(.event == "taxa.rejeitada" and .tentativa == 2)' "$LOGS" | wc -l | tr -d ' ') vez(es) rejeitada; 1ª tentativa rejeitada em compra $(jq -c 'select(.event == "taxa.rejeitada" and .tentativa == 1 and .origem == "compra")' "$LOGS" | wc -l | tr -d ' ') vez(es)"
    echo "# Critério: $criterio"
    echo
    if [ -n "$cid" ]; then caminho "$cid"; else echo "(nenhuma ocorrência nesta execução)"; fi
} > "$OUT/M04-nova-tentativa.txt"

# M13: a vida de um disjuntor (o primeiro que abriu): abre → recusa → meio-aberto → fecha.
# Prefere o disjuntor do /sell (o que mais pesa na avaliação); senão, o primeiro que abriu.
nome="$(jq -r 'select(.event == "disjuntor.aberto") | .disjuntor' "$LOGS" | tr -d '\r' | sort -u | grep -x airlineshub-sell)"
[ -n "$nome" ] || nome="$(jq -r 'select(.event == "disjuntor.aberto") | .disjuntor' "$LOGS" | tr -d '\r' | head -1)"
{
    echo "# M13 Disjuntor por dependência, Resilience4j (Quarantine; Leaky Bucket Counter)"
    echo "# Execução: $(jq -r '"\(.versao) \(.commit[0:7]) · usuário \(.usuario)"' "$D/meta.json")"
    echo "# Eventos disjuntor.* em toda a execução, por disjuntor e tipo:"
    jq -r 'select(.event | startswith("disjuntor.")) | "\(.disjuntor) \(.event)"' "$LOGS" | sort | uniq -c | sed 's/^/#   /'
    echo
    if [ -n "$nome" ]; then
        echo "# Ciclo do disjuntor \"$nome\" (até o primeiro fechamento; só as 2 primeiras recusas de cada abertura):"
        jq -c --arg n "$nome" 'select((.event | startswith("disjuntor.")) and .disjuntor == $n)' "$LOGS" \
            | awk '/disjuntor.aberto/ { r = 0 } /disjuntor.chamada_recusada/ { if (++r > 2) next } { print } /disjuntor.fechado/ { exit }'
    else
        echo "(nenhum disjuntor abriu nesta execução)"
    fi
} > "$OUT/M13-disjuntores.txt"

# M14: /status com o maior número de disjuntores abertos (e, no empate, mais bônus pendentes).
{
    echo "# M14 GET /status (estado dos mecanismos)"
    echo "# Execução: $(jq -r '"\(.versao) \(.commit[0:7]) · usuário \(.usuario)"' "$D/meta.json")"
    echo "# Consultas: $(wc -l < "$D/status.jsonl" | tr -d ' ') (uma a cada STATUS_A_CADA_S); respostas por código HTTP:"
    jq -r .http "$D/status.jsonl" | sort | uniq -c | sed 's/^/#   /'
    echo
    echo "# A consulta com mais disjuntores abertos (no empate, mais bônus pendentes):"
    jq -sc 'map(select(.http == "200"))
            | sort_by([(.corpo.disjuntores | to_entries | map(select(.value.estado == "aberto")) | length),
                       (.corpo.bonus.pendentes // 0)]) | last // "(nenhuma resposta 200)"' "$D/status.jsonl" | jq .
    echo
    echo "# Bônus pendentes ao longo do tempo (ts, pendentes, disjuntores abertos):"
    jq -r 'select(.http == "200") | "\(.ts[11:19])  \(.corpo.bonus.pendentes)  \([.corpo.disjuntores | to_entries[] | select(.value.estado == "aberto") | .key] | join(","))"' "$D/status.jsonl" \
        | awk '{ k = $2 " " $3 } k != prev { print; prev = k }' | sed 's/^/#   /'
} > "$OUT/M14-status.txt"

rm -f "$LOGS"
for f in "$OUT"/M*.txt; do
    printf '   %-34s %s\n' "$(basename "$f")" "$(grep -c '^{' "$f") linhas de evento"
done
