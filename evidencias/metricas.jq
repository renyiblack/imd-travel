# metricas.jq — métricas de UMA execução (chamado pelo medir.sh). Mesma fonte e mesmas regras
# para as duas versões. Entradas (--slurpfile): $meta, $compras, $sales, $points, $estoque, $logs,
# $status. Saída: um objeto JSON (metricas.json).

def r3: if . == null then null else (. * 1000 | round) / 1000 end;
def perc(p): sort as $s | ($s | length) as $n
    | if $n == 0 then null else $s[((p * $n) | ceil) - 1] end;
def media: if length == 0 then null else (add / length) end;
def contar(f): group_by(f) | map({key: (.[0] | f | tostring), value: length}) | from_entries;
def base_path: (.path // "") | split("?")[0];

$meta[0] as $m
| $m.prefixo as $pre
| ($compras) as $C
| ($logs) as $L
| ($sales[0] | [.. | objects | select(.user? == $m.usuario)]) as $S
| (($points[0].entries // [])) as $P
| ($L | map(select(.ts <= $m.fimAssentamento))) as $Lexec
| def da_execucao: (.cid // "") | startswith($pre + "-") and (endswith("-estoque") | not);

# ---- o que o AirlinesHub fez com cada /sell (pela fonte, não pelo IMDTravel) ----
($L | map(select(.svc == "airlineshub" and (base_path == "/sell") and da_execucao))) as $sellL
| ($sellL | map(select(.event == "resposta.enviada" and .status == 201) | .cid) | unique) as $confirmados
| ($sellL | map(select(.event == "resposta.omitida" and .statusOmitido == 201) | .cid) | unique) as $omitidos
| ($confirmados + $omitidos | unique) as $vendidos
| ($sellL | map(select(.event == "requisicao.recebida")) | group_by(.cid) | map(length)) as $sellPorCid
| ($S | map(.correlationId)) as $cidsVendas

# ---- respostas ao cliente ----
| ($C | map(select(.status != "000")) | map(.tempoS)) as $T
| ($C | map(select(.status == "201")) | map(.tempoS)) as $T201
| ($C | map({t: .t0ms, d: 1}) + ($C | map({t: (.t0ms + (.tempoS * 1000)), d: -1}))
      | sort_by(.t, .d) | reduce .[] as $e ({c: 0, max: 0}; .c += $e.d | .max = ([.max, .c] | max)) | .max) as $concMax

# ---- valores ----
| def invalida: (.rate | type) != "number" or .rate < $m.rateMin or .rate > $m.rateMax
      or ((.valueBRL | type) != "number") or ((.valueUSD | type) != "number")
      or ((((.valueUSD * .rate * 100) | round) / 100 - .valueBRL) | fabs) > 0.011;
($S | map(select(invalida))) as $SInv
| ($C | map(select((.status == "201" or .status == "200") and (.corpo | type) == "object") | select(.corpo | invalida))) as $CInv

# ---- estoque ----
| ($estoque | map($m.assentosPorPar - .seatsAvailable) | add // 0) as $consumidosEstoque

# ---- bônus ----
| ($P | map(select((.cid // "") | startswith($pre + "-")))) as $Prun
| ($Prun | map(.cid) | unique) as $cidsBonus
| ($Prun | group_by(.cid) | map(select(length > 1)) | length) as $bonusDup
| ($confirmados - $cidsBonus) as $devidosSemBonus
| ($cidsBonus - $confirmados) as $bonusSemConfirmacao

# ---- erros ao cliente com assento vendido (P4) ----
| ($C | map(select(.status != "201" and .status != "200") | select(.cid as $c | $vendidos | index($c)))) as $erroComVenda
| ($C | map(select(.status == "201") | select(.cid as $c | $confirmados | index($c) | not))) as $okSemVenda

# ---- eventos ----
| ($Lexec | map(select(.svc == "imdtravel"))) as $LI
| ($LI | map(.event) | contar(.)) as $eventosImd
| ($Lexec | map(select(.event == "falha.disparada")) | contar("\(.svc) \(.endpoint)")) as $janelas
| ($Lexec | map(select(.event == "falha.corrupcao")) | contar(.variante)) as $corrupcoes
| ($Lexec | map(select(.event == "falha.crash.inicio")) | length) as $crashes
| ($Lexec | map(select(.event == "requisicao.recebida" and .svc != "imdtravel" and base_path != "/health"))) as $recebidas
| ($status | map(select(.http == "200") | .corpo)) as $ST

| {
    versao: $m.versao, commit: $m.commit, usuario: $m.usuario, inicioCarga: $m.inicioCarga,
    falhas: $m.falhas,
    compras: {
      tentadas: ($C | length),
      concluidas201: ($C | map(select(.status == "201")) | length),
      concluidas201ComValorValido: ($C | map(select(.status == "201" and ((.corpo | type) != "object" or (.corpo | invalida | not)))) | length),
      porCodigo: ($C | contar(.status)),
      semResposta: ($C | map(select(.status == "000")) | length),
      concorrenciaMax: $concMax,
      erros: ($C | map(select(.status != "201" and .status != "200")) | contar(
                if (.corpo | type) == "object" then (.corpo.error // .corpo.detail // "?") else "sem corpo" end)),
      degradacoes: ($C | map(select(.status == "201" or .status == "200") | (.corpo.degradations // []) | join("+") | if . == "" then "nenhuma" else . end) | contar(.))
    },
    tempoS: {
      media: ($T | media | r3), p95: ($T | perc(0.95) | r3), max: ($T | max | r3),
      media201: ($T201 | media | r3), p95_201: ($T201 | perc(0.95) | r3),
      acimaDoPrazo: ($C | map(select(.status == "000" or .tempoS > $m.prazoS)) | length)
    },
    vendas: {
      registradas: ($S | length),
      porStatus: ($S | contar(.status // "(sem status)")),
      invalidasEmSales: ($SInv | length),
      exemplosInvalidas: ($SInv | map({correlationId, rate, valueUSD, valueBRL}) | .[0:5]),
      invalidasDevolvidas: ($CInv | length)
    },
    assentos: {
      consumidosEstoque: $consumidosEstoque,
      paresLidos: ($estoque | length),
      vendidosPeloLog: ($vendidos | length),
      confirmados201: ($confirmados | length),
      omitidos: ($omitidos | length),
      semVendaRegistrada: ($vendidos | map(select(. as $c | $cidsVendas | index($c) | not)) | length),
      semVendaPorEstoque: ($consumidosEstoque - ($S | length)),
      sellMaxPorCid: ($sellPorCid | max // 0)
    },
    bonus: {
      devidos: ($confirmados | length),
      creditados: ($cidsBonus | length),
      entradas: ($Prun | length),
      duplicados: $bonusDup,
      devidosSemCredito: ($devidosSemBonus | length),
      creditadosSemConfirmacao: ($bonusSemConfirmacao | length),
      pendentesNoFim: ($ST | last | .bonus.pendentes // null)
    },
    propriedades: {
      P1_acimaDoPrazo: ($C | map(select(.status == "000" or .tempoS > $m.prazoS)) | length),
      P2_comprasComValorInvalido: ((($SInv | map(.correlationId)) + ($CInv | map(.cid))) | unique | length),
      P3_cidsComMaisDeUmSell: ($sellPorCid | map(select(. > 1)) | length),
      P4_erroComAssentoVendido: ($erroComVenda | length),
      P4_201SemVendaConfirmada: ($okSemVenda | length),
      P5_bonusFaltando: ($devidosSemBonus | length),
      P5_bonusDuplicados: $bonusDup,
      P6_cacheAcimaDaIdade: ($LI | map(select((.event == "voo.cache_usado" or .event == "taxa.cache_usada") and .idadeSec > .idadeMaxSec)) | length)
    },
    falhasInjetadas: {
      janelasAbertas: $janelas,
      corrupcoesDaTaxa: $corrupcoes,
      crashesDoFidelity: $crashes,
      requisicoesAfetadas: ($Lexec | map(select(.event == "falha.aplicada")) | contar("\(.svc) \(.endpoint)"))
    },
    chamadasRecebidas: {
      total: ($recebidas | contar("\(.svc) \(base_path)")),
      dasCompras: ($recebidas | map(select(da_execucao)) | contar("\(.svc) \(base_path)")),
      segundoPlano: ($recebidas | map(select(da_execucao | not)) | contar("\(.svc) \(base_path)"))
    },
    mecanismos: {
      eventos: ($eventosImd | with_entries(select(.key | test("^(chamada\\.timeout|prazo\\.|chamada\\.nao_iniciada|taxa\\.|voo\\.|venda\\.|bonus\\.|disjuntor\\.)")))),
      bonusEntreguePorOrigem: ($LI | map(select(.event == "bonus.entregue")) | contar(.origem // "?")),
      novaTentativa: ($LI | map(select(da_execucao)) | group_by(.cid)
          | map(select(any(.[]; .event == "taxa.rejeitada" and .tentativa == 1)))
          | {comprasComTaxaRejeitadaNa1a: length,
             fizeram2aTentativa: map(select(map(select(.event == "chamada.enviada" and .dep == "exchange")) | length >= 2)) | length,
             salvasPela2a: map(select((map(select(.event == "chamada.enviada" and .dep == "exchange")) | length >= 2)
                                      and (any(.[]; .event == "taxa.cache_usada") | not)
                                      and (any(.[]; .event == "taxa.rejeitada" and .tentativa == 2) | not))) | length}),
      statusConsultas: ($status | length),
      statusHttp: ($status | contar(.http)),
      statusMaxPendentes: ($ST | map(.bonus.pendentes // 0) | max // null),
      statusDisjuntoresAbertos: ($ST | map(.disjuntores // {} | to_entries[] | select(.value.estado == "aberto") | .key) | contar(.))
    }
  }
