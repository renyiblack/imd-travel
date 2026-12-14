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
    def ev(k): .mecanismos.eventos[k] // 0;
    {nome: $nome, versao, valores: [
      .compras.tentadas, .compras.concluidas201, .compras.concluidas201ComValorValido, cod("200"), cod("409"), cod("500"), cod("502"),
      cod("503"), cod("504"), .compras.semResposta, .tempoS.media, .tempoS.p95, .tempoS.max,
      .tempoS.acimaDoPrazo, .compras.concorrenciaMax, .vendas.registradas, .vendas.invalidasEmSales,
      .vendas.invalidasDevolvidas, .assentos.consumidosEstoque, .assentos.semVendaRegistrada,
      .bonus.devidos, .bonus.creditados, .bonus.devidosSemCredito, .bonus.duplicados,
      .bonus.pendentesNoFim, .propriedades.P4_erroComAssentoVendido,
      .propriedades.P3_cidsComMaisDeUmSell, jan("airlineshub /flight"), jan("airlineshub /sell"),
      jan("exchange /convert"), .falhasInjetadas.crashesDoFidelity, cham("airlineshub /flight"),
      cham("airlineshub /sell"), cham("exchange /convert"), cham("fidelity /bonus"),
      cham("fidelity /points"),
      ev("chamada.timeout"), (.mecanismos.novaTentativa.salvasPela2a // 0), ev("taxa.cache_usada"),
      ev("voo.cache_usado"), ev("voo.preenchido"), ev("venda.nao_confirmada"), ev("bonus.pendente_registrado"),
      ev("bonus.entregue"), ev("disjuntor.aberto"), ev("disjuntor.chamada_recusada")]}' "$f"
done | jq -rs '
def mediana: map(select(. != null)) | sort | if length == 0 then null else .[(length - 1) / 2 | floor] end;
def fmt: if . == null then "–" elif type == "number" then (. * 1000 | round / 1000 | tostring) else tostring end;
[ "Compras tentadas", "Concluídas (201)", "201 com valor válido (taxa em [5,0 ; 6,0])", "200 (venda não confirmada; só existe na FT)", "409", "500",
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
  "Chamadas recebidas: GET /points",
  "M1 chamadas cortadas pelo timeout (chamada.timeout)", "M4 compras salvas pela 2ª tentativa do /convert",
  "M5 compras com o último valor bom da taxa (taxa.cache_usada)", "M6 compras com o preço do cache (voo.cache_usado)",
  "M7 preços preenchidos pela resposta atrasada (voo.preenchido)", "M9 /sell sem resposta → 200, sem repetir (venda.nao_confirmada)",
  "M11 bônus que foram para o outbox (bonus.pendente_registrado)", "M11/M12 bônus entregues pelo worker (bonus.entregue)",
  "M13 aberturas de disjuntor (disjuntor.aberto)", "M13 chamadas recusadas pelo disjuntor (disjuntor.chamada_recusada)" ] as $rotulos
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
