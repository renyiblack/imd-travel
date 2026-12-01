# BASELINE sob as falhas injetadas — resumo das medições

Medição feita em 2026-12-01, entre 20:52 e 21:05 UTC, numa só máquina (Windows 11, Docker Desktop
28.5.1, compose v2.40.3, Git Bash, jq 1.8.2).

**O que foi medido**
- **Commit:** `b7afa15`. A medição foi feita quando esse commit ainda se chamava `c63967a`: o conteúdo é o mesmo, só a mensagem foi reescrita depois. Só o compose (`parte2` + `FAULT_*`) e o `cenario.sh` mudaram. O código do
  IMDTravel é byte a byte o da tag `BASELINE` (`624e47d`): `git diff BASELINE b7afa15 -- src pom.xml Dockerfile` vazio.
- **IMDTravel:** `imdtravel-imdtravel:baseline`, construído localmente desse código (`sha256:f635bf63ce36…`).
- **Dependências:** as imagens `parte2` do Docker Hub:
  - `gibeonufrn/imdtravel-airlineshub@sha256:93bdd9e56bb4…`
  - `gibeonufrn/imdtravel-exchange@sha256:c180e6b4272a…`
  - `gibeonufrn/imdtravel-fidelity@sha256:945d685a4d4d…`
- **FAULT_*:** cada `.txt` traz o `printenv` real dos três containers durante a execução. Na tabela, só
  aparecem as que não estavam em 0.

Todos os números da tabela foram lidos das saídas em `tests/parte2-baseline/*.txt`, nenhum foi estimado.
Os logs filtrados ficam em `logs/`: eventos `falha.*` e `resposta.omitida`, todos os eventos com o cid da
execução, mais `ERROR`/`WARN` do IMDTravel e da dependência afetada.

## Tabela

Legenda: **Cons.** = assentos consumidos no AirlinesHub · **Vendas** = linhas do usuário em `/sales` ·
**Bônus** = `entries` no `/points` · **Taxa fora** = vendas com taxa fora de [5,0 ; 6,0], devolvidas na
resposta 201 / gravadas em `/sales` · **Tempo máx.** = maior `time_total` do curl.

| Cenário (arquivo) | Commit · imagens | FAULT_* ligadas | Compras | 201 | 500 | Outros | Tempo máx. (s) | Cons. | Vendas | Bônus | Taxa fora (dev./grav.) | Propriedades violadas |
|---|---|---|---|---|---|---|---|---|---|---|---|---|
| normal (`normal.txt`) | b7afa15 · parte2 | nenhuma | 5 | 5 | 0 | 0 | 1,110 | 5 | 5 | 5 | 0 / 0 | nenhuma |
| tempo, padrão (`tempo.txt`) | b7afa15 · parte2 | `FLIGHT_P=1 FLIGHT_TTL_SEC=3` | 5 | 5 | 0 | 0 | 4,187 | 5 | 5 | 5 | 0 / 0 | P7 |
| tempo 1 8 (`tempo-1-8.txt`) | b7afa15 · parte2 | `FLIGHT_P=1 FLIGHT_TTL_SEC=8` | 5 | 5 | 0 | 0 | **9,045** | 5 | 5 | 5 | 0 / 0 | **P1**, P7 |
| omissão (`omissao.txt`) | b7afa15 · parte2 | `SELL_P=1 SELL_TTL_SEC=5` | 5 | 0 | 5 | 0 | **5,227** | 5 | **0** | **0** | 0 / 0 | **P1**, **P4**, P7 |
| resposta #1 (`resposta-1.txt`) | b7afa15 · parte2 | `CONVERT_P=1` (TTL 0) | 5 | 4 | 1 | 0 | 1,116 | 4 | 4 | 4 | **4 / 4** | **P2**, P6, P7 |
| resposta #2 (`resposta-2.txt`) | b7afa15 · parte2 | `CONVERT_P=1` (TTL 0) | 5 | 4 | 1 | 0 | 1,016 | 4 | 4 | 4 | **4 / 4** | **P2**, P6, P7 |
| resposta #3 (`resposta-3.txt`) | b7afa15 · parte2 | `CONVERT_P=1` (TTL 0) | 5 | 4 | 1 | 0 | 1,102 | 4 | 4 | 4 | **4 / 4** | **P2**, P6, P7 |
| resposta, 20 compras (`resposta-20x-1.txt`) ¹ | b7afa15 · parte2 | `CONVERT_P=1` (TTL 0) | 20 | 17 | 3 | 0 | 1,109 | **18** | 17 | 17 | **17 / 17** | **P2**, **P4**, P6, P7 |
| crash (`crash.txt`) | b7afa15 · parte2 | `BONUS_P=1 BONUS_TTL_SEC=10` | 5 | 0 | 5 | 0 | 0,909 | 5 | **0** | **0** | 0 / 0 | **P4**, **P5**, P7 |
| AirlinesHub pausado (`pausa-airlineshub.txt`) ² | b7afa15 · parte2 | nenhuma | 3 | 0 | 0 | 3 (`000`) | **60,016** (corte do curl) | 3 | 3 | 3 | 0 / 0 | **P1**, P4, P7 |
| Exchange pausado (`pausa-exchange.txt`) ² | b7afa15 · parte2 | nenhuma | 3 | 0 | 0 | 3 (`000`) | **60,009** (corte do curl) | 3 | 3 | 3 | 0 / 0 | **P1**, P4, P7 |
| Fidelity pausado (`pausa-fidelity.txt`) ² | b7afa15 · parte2 | nenhuma | 3 | 0 | 0 | 3 (`000`) | **60,009** (corte do curl) | 3 | 3 | 3 | 0 / 0 | **P1**, P4, **P5**, P7 |

¹ Execução extra, além das 3 pedidas. Nas 15 compras das três primeiras, a variante `rate=""` não foi
sorteada. Esta rodada foi feita para verificar a hipótese da seção abaixo.
² Pausa medida com as falhas desligadas, por `docker compose pause <svc>`: 3 compras disparadas uma por
segundo, com `curl --max-time 60`; depois `unpause`, 15 s de espera, balanço e reinício do IMDTravel.
Estoque, vendas e bônus foram lidos **depois** do `unpause`.

## Por que cada propriedade foi marcada

- **P1 (≤ 5000 ms).**
  - Tempo 1 8: 4 das 5 compras passaram de 5 s (9,04 / 8,28 / 7,17 / 5,85 s). Só a 5ª ficou abaixo (4,89 s).
  - Omissão: a compra 1 levou 5,23 s.
  - Pausa: nenhuma resposta em 60 s. No log do IMDTravel, as compras só terminaram depois do `unpause`,
    entre 60 420 e 63 115 ms.
  - Tempo padrão (ttl 3): não violou P1, máximo de 4,19 s, como previa a TESTES-FALHAS.md.
- **P2 (taxa válida).** Em todas as rodadas do cenário resposta, toda compra 201 foi devolvida **e** gravada
  com taxa `0`, negativa ou ×10^k. Exemplos: `rate=5488400000` → `valueBRL=2576803800000.00`; `rate=-5.5052`
  → `valueBRL=-2584.69`. Ver `sales-final.json`.
- **P4 (resposta honesta).**
  - Omissão e crash: 500 com o `/sell` já confirmado (201), ou seja, o assento foi vendido. Nos dois casos,
    5 de 5.
  - Resposta, 20 compras: a compra `-6` (`rate=""`) recebeu 500 depois de um `/sell` 201.
  - Pausa: o cliente não recebe nada, mas a venda é concluída depois (201 enviado a uma conexão já fechada).
- **P5 (Fidelity não essencial).**
  - Crash: as 5 compras falharam por causa do `/bonus`, e nenhum bônus foi creditado depois que o Fidelity
    voltou (0 de 5 devidos).
  - Fidelity pausado: as compras ficaram presas no `/bonus` por mais de 60 s.
- **P6 (compra possível sob Resposta).** Com `rate` não numérico (`"abc"`, `"NaN"`, `""`), a compra deu 500:
  1 de 5 em cada rodada e 3 de 20 na rodada extra. Sob Tempo, a compra continua possível, mas atrasada (P1).
- **P7 (falha rápida e deixa de sobrecarregar).** Com `p=1` (falha persistente), toda compra continuou chamando
  a dependência em falha. Não há corte:
  - tempo: 6 `falha.aplicada` (5 compras + a leitura do estoque);
  - omissão: 5 `resposta.omitida`;
  - resposta: 5 ou 20 `falha.corrupcao`;
  - crash: 5 `chamada.enviada /bonus`.
  No crash a falha é rápida (< 1 s) porque a conexão é recusada, mas o IMDTravel não para de tentar.
- **P3 (≤ 1 assento por compra)** não foi violada em nenhum cenário: em todos, os assentos consumidos são
  menos que as compras ou iguais a elas.

## Hipótese da seção 5.1 do relatório de descoberta (`rate=""`): **confirmada**

Rodada `resposta-20x-1`, compra `cen1796158742-6` (`logs/resposta-20x-1.log`):

```
20:59:28.671  exchange   falha.corrupcao   variante=nao_numerico  rateEnviado=""
20:59:28.674  imdtravel  chamada.respondida /convert status=200        ← "" aceito (vira null no BigDecimal)
20:59:28.675  imdtravel  chamada.enviada    /sell
20:59:29.120  imdtravel  chamada.respondida /sell    status=201        ← assento vendido
20:59:29.124  imdtravel  compra.falhou      NullPointerException: Cannot read field "scale" because "<parameter1>" is null
20:59:29.130  imdtravel  resposta.enviada   /buyTicket status=500
```

O balanço da rodada mostra o efeito: 18 assentos consumidos × 17 vendas × 17 bônus. Já os outros valores não
numéricos (`"abc"`, `"NaN"`) falham na desserialização (`RestClientException`) **antes** do `/sell`, em
cerca de 20 ms, sem consumir assento. A variante `"5,50"` não foi sorteada em nenhuma das 35 compras.

## Outras observações

- **Pausa: a compra não morre, só fica atrasada.** Sem timeout, a thread do IMDTravel espera a dependência
  voltar e conclui a compra inteira (assento, venda e bônus) mais de 60 s depois, quando o cliente já
  desistiu. No AirlinesHub pausado, o `/flight` só chegou ao serviço depois do `unpause` (`requisicao.recebida`
  às 21:01:44.994, 62 s depois do envio).
- **Fidelity pausado:** os 3 assentos foram vendidos com o Fidelity congelado, cerca de 1 s depois de cada
  pedido. A compra ficou presa só no `/bonus`.
- **Crash:** a primeira compra derrubou o Fidelity. No log do Fidelity aparecem `resposta.omitida`
  (`statusOmitido=200`) e depois `falha.crash.inicio`. O IMDTravel recebeu `IOException: header parser
  received no bytes` e, nas 4 seguintes, `ConnectException`. Depois que o Fidelity voltou, o usuário tinha 0
  pontos.
- **Omissão:** as 5 compras caíram na mesma janela de 5 s e foram encerradas juntas no fim dela. As durações
  vão de 5,23 s a 1,01 s porque as compras foram disparadas com 1 s de diferença.

## Como foi rodado

- `./cenario.sh` foi rodado com `MANTER=1`, para que os logs do container com a falha pudessem ser
  coletados antes de ele ser recriado. Logo depois, o runner fez o mesmo que o `desligar_falha` do
  script: `docker compose up -d --wait <svc>`, `restart imdtravel` e `up --no-deps --wait imdtravel`.
- As saídas foram gravadas sem os códigos de cor ANSI. Cada uma tem um cabeçalho com o comando, o commit, as
  imagens e as `FAULT_*` em vigor.
- `sales-final.json`: retrato do `GET /sales` no fim das medições, inclusive as vendas do `testes.sh` da E1.
