#!/usr/bin/env bash
# rodada.sh — a rodada oficial da Parte 3: N execuções de cada versão, intercaladas
# (BASELINE-1, FAULT-TOLERANT-1, BASELINE-2, ...), na mesma máquina e com o mesmo falhas.env.
#
# Uso: ./evidencias/rodada.sh [repeticoes] [pasta]
#   repeticoes  padrão 3
#   pasta       padrão evidencias/saidas/<AAAA-MM-DD>
#
# No fim: <pasta>/RESUMO.md (tabela com cada execução e a mediana) e, para cada execução,
# <execucao>/trechos/ (um trecho de log por mecanismo).

set -u
ESTE_DIR="$(cd "$(dirname "$0")" && pwd)"
N="${1:-3}"
PASTA="${2:-$ESTE_DIR/saidas/$(date +%F)}"
mkdir -p "$PASTA"

inicio=$(date +%s)
k=1
while [ "$k" -le "$N" ]; do
    for v in BASELINE FAULT-TOLERANT; do
        r="$(echo "$v" | tr 'A-Z' 'a-z')-$k"
        if [ -f "$PASTA/$r/metricas.json" ]; then
            echo "== $r já existe; pulando"
            continue
        fi
        rm -rf "${PASTA:?}/$r"
        echo "== $(date +%T) $r"
        "$ESTE_DIR/executar.sh" "$v" "$PASTA/$r" > /dev/null 2>&1
        if [ -f "$PASTA/$r/metricas.json" ]; then
            jq -r '"   201=\(.compras.concluidas201) códigos=\(.compras.porCodigo|tostring) p95=\(.tempoS.p95)s acimaDoPrazo=\(.tempoS.acimaDoPrazo) semVenda=\(.assentos.semVendaRegistrada) bônus=\(.bonus.devidos)×\(.bonus.creditados)"' "$PASTA/$r/metricas.json"
            "$ESTE_DIR/extrair-trechos.sh" "$PASTA/$r" > /dev/null 2>&1
        else
            echo "   ⚠ falhou; veja $PASTA/$r/saida.txt"
        fi
    done
    k=$(( k + 1 ))
done

"$ESTE_DIR/resumo.sh" "$PASTA" > "$PASTA/RESUMO.md"
echo "== rodada concluída em $(( ($(date +%s) - inicio) / 60 )) min; tabela em $PASTA/RESUMO.md"
