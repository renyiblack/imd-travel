#!/usr/bin/env bash
# resumo.sh — junta as métricas de várias execuções numa tabela comparativa (Markdown).
#
# Uso: ./evidencias/resumo.sh <pasta-com-as-execucoes> > <pasta>/RESUMO.md
# Lê <pasta>/baseline-*/metricas.json e <pasta>/fault-tolerant-*/metricas.json.
# Para cada versão: uma coluna por execução e a mediana.

set -u
D="${1:?uso: resumo.sh <pasta-com-as-execucoes>}"
ARQS=()
for v in baseline fault-tolerant; do
    for f in "$D"/$v-*/metricas.json; do [ -f "$f" ] && ARQS+=("$f"); done
done
[ ${#ARQS[@]} -gt 0 ] || { echo "nenhum metricas.json em $D" >&2; exit 1; }

for f in "${ARQS[@]}"; do
    jq -c --arg nome "$(basename "$(dirname "$f")")" '
    def cod(c): .compras.porCodigo[c] // 0;
    def jan(k): .falhasInjetadas.janelasAbertas[k] // 0;
    def cham(k): .chamadasRecebidas.total[k] // 0;
    {nome: $nome, versao, valores: [
      .compras.tentadas, .compras.concluidas201, cod("200"), cod("409"), cod("500"), cod("502"),
      cod("503"), cod("504"), .compras.semResposta, .tempoS.media, .tempoS.p95, .tempoS.max,
      .tempoS.acimaDoPrazo, .compras.concorrenciaMax, .vendas.registradas, .vendas.invalidasEmSales,
      .vendas.invalidasDevolvidas, .assentos.consumidosEstoque, .assentos.semVendaRegistrada,
      .bonus.devidos, .bonus.creditados, .bonus.devidosSemCredito, .bonus.duplicados,
      .bonus.pendentesNoFim, .propriedades.P4_erroComAssentoVendido,
      .propriedades.P3_cidsComMaisDeUmSell, jan("airlineshub /flight"), jan("airlineshub /sell"),
      jan("exchange /convert"), .falhasInjetadas.crashesDoFidelity, cham("airlineshub /flight"),
      cham("airlineshub /sell"), cham("exchange /convert"), cham("fidelity /bonus"),
      cham("fidelity /points")]}' "$f"
done | jq -rs '
def mediana: map(select(. != null)) | sort | if length == 0 then null else .[(length - 1) / 2 | floor] end;
def fmt: if . == null then "–" elif type == "number" then (. * 1000 | round / 1000 | tostring) else tostring end;
[ "Compras tentadas", "Concluídas (201)", "200 (venda não confirmada; só existe na FT)", "409", "500",
  "502", "503", "504", "Sem resposta (curl > 60 s)", "Tempo médio (s)", "Tempo p95 (s)",
  "Tempo máximo (s)", "Compras acima do prazo total (5 s)", "Concorrência máxima (compras em voo)",
  "Vendas registradas em /sales", "Vendas com valor inválido em /sales",
  "Valores inválidos devolvidos ao cliente", "Assentos consumidos (estoque)",
  "Assentos consumidos sem venda registrada", "Bônus devidos (/sell 201)", "Bônus creditados",
  "Bônus devidos e não creditados", "Bônus duplicados", "Bônus pendentes no fim (/status)",
  "Erro ao cliente com assento vendido (P4)", "cids com mais de um /sell (P3)",
  "Janelas de Tempo abertas (/flight)", "Janelas de Omissão abertas (/sell)",
  "Respostas corrompidas (/convert)", "Crashes do Fidelity (/bonus)",
  "Chamadas recebidas: GET /flight", "Chamadas recebidas: POST /sell",
  "Chamadas recebidas: GET /convert", "Chamadas recebidas: POST /bonus",
  "Chamadas recebidas: GET /points" ] as $rotulos
| (map(select(.versao == "BASELINE"))) as $B
| (map(select(.versao == "FAULT-TOLERANT"))) as $F
| "| Métrica | " + ($B | map(.nome) | join(" | ")) + " | **BASELINE (mediana)** | "
    + ($F | map(.nome) | join(" | ")) + " | **FAULT-TOLERANT (mediana)** |",
  "|---|" + ([range(0; ($B | length) + ($F | length) + 2)] | map("---:") | join("|")) + "|",
  (range(0; $rotulos | length) as $k
    | "| " + $rotulos[$k] + " | "
      + ($B | map(.valores[$k] | fmt) | join(" | ")) + " | **" + ($B | map(.valores[$k]) | mediana | fmt) + "** | "
      + ($F | map(.valores[$k] | fmt) | join(" | ")) + " | **" + ($F | map(.valores[$k]) | mediana | fmt) + "** |")
'
