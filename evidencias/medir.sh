#!/usr/bin/env bash
# medir.sh — calcula as métricas de uma execução do executar.sh e imprime o resumo.
#
# Uso: ./evidencias/medir.sh <pasta-da-execucao>
# Gera <pasta>/metricas.json (regras em evidencias/metricas.jq, iguais para as duas versões).

set -u
ESTE_DIR="$(cd "$(dirname "$0")" && pwd)"
D="${1:?uso: medir.sh <pasta-da-execucao>}"
for f in meta.json compras.jsonl sales.json estoque.jsonl status.jsonl; do
    [ -f "$D/$f" ] || { echo "falta $D/$f" >&2; exit 1; }
done
[ -s "$D/points.json" ] || echo '{"entries":[]}' > "$D/points.json"

TMP="$(mktemp)"
cat "$D"/logs/*.jsonl > "$TMP"
jq -n -f "$ESTE_DIR/metricas.jq" \
    --slurpfile meta "$D/meta.json" --slurpfile compras "$D/compras.jsonl" \
    --slurpfile sales "$D/sales.json" --slurpfile points "$D/points.json" \
    --slurpfile estoque "$D/estoque.jsonl" --slurpfile logs "$TMP" \
    --slurpfile status "$D/status.jsonl" > "$D/metricas.json" || { rm -f "$TMP"; exit 1; }
rm -f "$TMP"

printf '\n== Métricas (%s)\n' "$D/metricas.json"
jq -r '
  "   versão                          \(.versao) (\(.commit[0:7]))",
  "   compras tentadas / 201          \(.compras.tentadas) / \(.compras.concluidas201)",
  "   respostas por código            \(.compras.porCodigo | to_entries | map("\(.key)=\(.value)") | join("  "))",
  "   concorrência máxima             \(.compras.concorrenciaMax)",
  "   tempo médio / p95 / máx (s)     \(.tempoS.media) / \(.tempoS.p95) / \(.tempoS.max)",
  "   acima do prazo (5 s)            \(.tempoS.acimaDoPrazo)",
  "   vendas registradas              \(.vendas.registradas) \(.vendas.porStatus)",
  "   inválidas em /sales             \(.vendas.invalidasEmSales) (devolvidas ao cliente: \(.vendas.invalidasDevolvidas))",
  "   assentos consumidos (estoque)   \(.assentos.consumidosEstoque) (log: \(.assentos.vendidosPeloLog) = \(.assentos.confirmados201) confirmados + \(.assentos.omitidos) omitidos)",
  "   assentos sem venda registrada   \(.assentos.semVendaRegistrada)",
  "   bônus devidos × creditados      \(.bonus.devidos) × \(.bonus.creditados) (duplicados \(.bonus.duplicados), pendentes no fim \(.bonus.pendentesNoFim))",
  "   janelas de falha abertas        \(.falhasInjetadas.janelasAbertas | to_entries | map("\(.key)=\(.value)") | join("  "))",
  "   propriedades                    \(.propriedades | to_entries | map("\(.key)=\(.value)") | join("  "))"
' "$D/metricas.json"
