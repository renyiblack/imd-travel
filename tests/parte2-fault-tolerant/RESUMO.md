# FAULT-TOLERANT sob as falhas injetadas — resumo e comparação com a BASELINE

Medição feita em 2026-12-02, entre 02:41 e 03:15 UTC, na mesma máquina da BASELINE (Windows 11,
Docker Desktop 28.5.1, compose v2.40.3, Git Bash, jq 1.8.2).

**O que foi medido**
- **Código do IMDTravel:** o do commit `e23adc3`. Até a tag `FAULT-TOLERANT`, o único código acrescentado
  é o `GET /status` (`dd7ff46`), só leitura e fora do caminho da compra: `pom.xml`, `Dockerfile`,
  `docker-compose.yml` e toda a lógica de compra, taxa, voo, bônus e disjuntores são os mesmos que
  foram medidos. Os demais commits só acrescentam testes, evidências e documentação.
- **IMDTravel:** `imdtravel-imdtravel:parte2`, construído localmente desse código (`sha256:413a98ea8643…`).
- **Dependências:** as **mesmas imagens** da BASELINE:
  - `gibeonufrn/imdtravel-airlineshub@sha256:93bdd9e56bb4…`
  - `gibeonufrn/imdtravel-exchange@sha256:c180e6b4272a…`
  - `gibeonufrn/imdtravel-fidelity@sha256:945d685a4d4d…`
- **Parâmetros:** os padrões do `docker-compose.yml`, com os disjuntores ligados (`CB_ENABLED=true`).
  Cada `.txt` traz o cabeçalho com o commit, as imagens, `CB_ENABLED` e o `printenv` real das
  `FAULT_*` dos três containers durante a execução.

Os cenários e parâmetros são os mesmos da BASELINE ([`tests/parte2-baseline/RESUMO.md`](../parte2-baseline/RESUMO.md)),
rodados do mesmo jeito: `./cenario.sh` com `MANTER=1` pelo
[`rodar-cenario.sh`](../parte2/scripts/rodar-cenario.sh), que guarda a saída e os logs filtrados
(`logs/`) e depois recria a dependência e reinicia o IMDTravel. Todos os números das tabelas foram
lidos das saídas com o [`linha-resumo.sh`](../parte2/scripts/linha-resumo.sh), que, rodado sobre as
saídas da BASELINE, reproduz exatamente a tabela da BASELINE. Nenhum número foi estimado.

## 1. BASELINE × FAULT-TOLERANT

Legenda: **B** = BASELINE (`624e47d`), **FT** = FAULT-TOLERANT · **Cons.** = assentos consumidos no
AirlinesHub · **Vendas** = linhas do usuário em `/sales` (confirmadas e não confirmadas) · **Bônus** =
`entries` no `/points` na hora do balanço do `cenario.sh` · **Taxa fora** = vendas com taxa fora de
[5,0 ; 6,0], devolvidas na resposta 201 / gravadas em `/sales` · **Tempo máx.** = maior `time_total`
do curl.

| Cenário (arquivo) | Versão | FAULT_* ligadas | Compras | 201 | 200 | 500 | Outros | Tempo máx. (s) | Cons. | Vendas | Bônus | Taxa fora (dev./grav.) | Propriedades violadas |
|---|---|---|---|---|---|---|---|---|---|---|---|---|---|
| normal (`normal.txt`) | B | nenhuma | 5 | 5 | 0 | 0 | 0 | 1,110 | 5 | 5 | 5 | 0 / 0 | nenhuma |
| | **FT** | nenhuma | 5 | 5 | 0 | 0 | 0 | 0,981 | 5 | 5 | 5 | 0 / 0 | **nenhuma** |
| tempo, padrão (`tempo.txt`) | B | `FLIGHT_P=1 FLIGHT_TTL_SEC=3` | 5 | 5 | 0 | 0 | 0 | 4,187 | 5 | 5 | 5 | 0 / 0 | P7 |
| | **FT** | `FLIGHT_P=1 FLIGHT_TTL_SEC=3` | 5 | 5 | 0 | 0 | 0 | 1,452 | 5 | 5 | 5 | 0 / 0 | **nenhuma** |
| tempo 1 8 (`tempo-1-8.txt`) | B | `FLIGHT_P=1 FLIGHT_TTL_SEC=8` | 5 | 5 | 0 | 0 | 0 | 9,045 | 5 | 5 | 5 | 0 / 0 | P1, P7 |
| | **FT** | `FLIGHT_P=1 FLIGHT_TTL_SEC=8` | 5 | 5 | 0 | 0 | 0 | 1,644 | 5 | 5 | 5 | 0 / 0 | **nenhuma** |
| omissão (`omissao.txt`) | B | `SELL_P=1 SELL_TTL_SEC=5` | 5 | 0 | 0 | 5 | 0 | 5,227 | 5 | 0 | 0 | 0 / 0 | P1, P4, P7 |
| | **FT** | `SELL_P=1 SELL_TTL_SEC=5` | 5 | 0 | 5 | 0 | 0 | 2,619 | 5 | 5 ³ | 0 ³ | 0 / 0 | **nenhuma** |
| resposta #1 (`resposta-1.txt`) | B | `CONVERT_P=1` (TTL 0) | 5 | 4 | 0 | 1 | 0 | 1,116 | 4 | 4 | 4 | 4 / 4 | P2, P6, P7 |
| | **FT** | `CONVERT_P=1` (TTL 0) | 5 | 5 | 0 | 0 | 0 | 0,925 | 5 | 5 | 5 | 0 / 0 | **nenhuma** |
| resposta #2 (`resposta-2.txt`) | B | `CONVERT_P=1` (TTL 0) | 5 | 4 | 0 | 1 | 0 | 1,016 | 4 | 4 | 4 | 4 / 4 | P2, P6, P7 |
| | **FT** | `CONVERT_P=1` (TTL 0) | 5 | 5 | 0 | 0 | 0 | 1,050 | 5 | 5 | 5 | 0 / 0 | **nenhuma** |
| resposta #3 (`resposta-3.txt`) | B | `CONVERT_P=1` (TTL 0) | 5 | 4 | 0 | 1 | 0 | 1,102 | 4 | 4 | 4 | 4 / 4 | P2, P6, P7 |
| | **FT** | `CONVERT_P=1` (TTL 0) | 5 | 5 | 0 | 0 | 0 | 0,929 | 5 | 5 | 5 | 0 / 0 | **nenhuma** |
| resposta, 20 compras (`resposta-20x-1.txt`) | B | `CONVERT_P=1` (TTL 0) | 20 | 17 | 0 | 3 | 0 | 1,109 | 18 | 17 | 17 | 17 / 17 | P2, P4, P6, P7 |
| | **FT** | `CONVERT_P=1` (TTL 0) | 20 | 20 | 0 | 0 | 0 | 1,014 | 20 | 20 | 20 | 0 / 0 | **nenhuma** |
| crash (`crash.txt`) | B | `BONUS_P=1 BONUS_TTL_SEC=10` | 5 | 0 | 0 | 5 | 0 | 0,909 | 5 | 0 | 0 | 0 / 0 | P4, P5, P7 |
| | **FT** | `BONUS_P=1 BONUS_TTL_SEC=10` | 5 | 5 | 0 | 0 | 0 | 0,819 | 5 | 5 | 0 → **5** ⁴ | 0 / 0 | **nenhuma** |
| AirlinesHub pausado (`pausa-airlineshub.txt`) ² | B | nenhuma | 3 | 0 | 0 | 0 | 3 (`000`) | 60,016 (corte do curl) | 3 | 3 | 3 | 0 / 0 | P1, P4, P7 |
| | **FT** | nenhuma | 3 | 0 | 3 | 0 | 0 | 3,344 | 3 | 3 ³ | 0 ³ | – ⁵ | **nenhuma** |
| Exchange pausado (`pausa-exchange.txt`) ² | B | nenhuma | 3 | 0 | 0 | 0 | 3 (`000`) | 60,009 (corte do curl) | 3 | 3 | 3 | 0 / 0 | P1, P4, P7 |
| | **FT** | nenhuma | 3 | 3 | 0 | 0 | 0 | 1,409 | 3 | 3 | 3 | – ⁵ | **nenhuma** |
| Fidelity pausado (`pausa-fidelity.txt`) ² | B | nenhuma | 3 | 0 | 0 | 0 | 3 (`000`) | 60,009 (corte do curl) | 3 | 3 | 3 | 0 / 0 | P1, P4, P5, P7 |
| | **FT** | nenhuma | 3 | 3 | 0 | 0 | 0 | 0,968 | 3 | 3 | 3 | – ⁵ | **nenhuma** |

Degradações declaradas nas compras FT (do log `compra.concluida`/`venda.nao_confirmada`): tempo e
tempo 1 8, 5× `flight-cached`; omissão, 5× `sale-unconfirmed`; resposta, 5× (e 20×) `rate-cached`;
crash, 5× `bonus-pending`; AirlinesHub pausado, 3× `flight-cached + sale-unconfirmed`; Exchange
pausado, 3× `rate-cached`; Fidelity pausado, 3× `bonus-pending`; normal, nenhuma.

² Pausa como na BASELINE: 3 compras, uma por segundo, com a dependência pausada (`docker compose pause`)
por cerca de 60 s (60,2 / 58,4 / 58,0 s; na BASELINE, o tempo que o curl esperou), depois `unpause` e
balanço. Feita com o [`pausa.sh`](../parte2/scripts/pausa.sh) (`N=3 DEPOIS=0 EXTRA_PAUSA=55`), que
antes aquece o cache de preço do IMD100 com uma compra em cada dia (outro usuário) e usa os dias 2 a 4
em vez de só o dia 2. Na FT, nenhuma compra ficou esperando: todas responderam com a dependência ainda
pausada.

³ **Por desenho.** No `/sell` sem resposta (Omissão, AirlinesHub pausado), a compra é **200
`sale-unconfirmed`**: a venda é gravada em `/sales` como `unconfirmed` e **nenhum bônus é creditado**,
porque não se sabe se ela aconteceu. O `cenario.sh omissao` mostra "⚠ 5 assento(s) vendido(s) sem
bônus creditado": o AirlinesHub processou os 5 `/sell` e omitiu as respostas. No AirlinesHub pausado,
os 3 `/sell` represados foram processados depois do `unpause` (3 assentos), e as 3 vendas estão em
`/sales` como `unconfirmed`. A resposta foi honesta, porque o IMDTravel não podia saber (P4), e o
`/sell` não foi repetido (P3).

⁴ **Crash: "0 ⚠" no `cenario.sh` × 5 depois de desligar a falha.** Com `p=1`, todo `POST /bonus` derruba
o Fidelity de novo, então nenhum bônus pode ser entregue enquanto a falha está ligada. O
`cenario.sh` conta os pontos com ela ligada e mostra "bônus creditados 0" com "⚠ 5 assento(s) vendido(s)
sem bônus creditado". Os 5 bônus estavam no outbox. Depois que o runner desligou a falha (recriou o
Fidelity e reiniciou o IMDTravel), o worker entregou os 5, cada um com o cid da compra original:
[`crash-bonus-depois.txt`](crash-bonus-depois.txt) mostra `entradas 5`, um por cid (`-1` a `-5`),
`duplicados 0`, todos `reenviado` na 2ª tentativa, entre 21 e 25 s depois da compra. Na BASELINE, as 5
compras deram 500 com o assento vendido e nenhum bônus foi creditado depois (0 de 5).

⁵ O `pausa.sh` não imprime a taxa de cada resposta. As taxas das pausas são conferidas no
`testes-propriedades.sh` (P2 e P6 com o Exchange fora).

## 2. Testes das propriedades

Saída completa de uma rodada de [`tests/parte2/testes-propriedades.sh`](../parte2/testes-propriedades.sh)
em [`propriedades/testes-propriedades.txt`](propriedades/testes-propriedades.txt) (com as respostas de
cada compra em `propriedades/*.jsonl` e os logs em `propriedades/logs/`): **49 de 49 aprovados**, em
20 min 37 s. Cada teste imprime o critério e os valores medidos; [`propriedades/resultados.txt`](propriedades/resultados.txt)
tem só os veredictos.

| Propriedade | Testes | Aprovados | Pior valor medido |
|---|---|---|---|
| P1 (≤ 5000 ms) | tempo 1 8, omissão, crash, resposta, pausas de 30 s das três dependências; e as 3 combinações | 10 | 3,38 s (AirlinesHub pausado) |
| P2 (taxa válida) | resposta p=1 e p=0,5 (20 compras cada); tempo+resposta e tempo+resposta+crash | 4 | 0 taxas fora, em 64 respostas e 64 vendas |
| P3 (≤ 1 assento) | omissão p=1 (15 compras); as 3 combinações | 4 | no máximo 1 `/sell` por cid; 6 assentos para 15 compras na omissão |
| P4 (resposta honesta) | normal, omissão, crash (forma da resposta e 201 só com `/sell` 201 no log do AirlinesHub); as 3 combinações | 9 | 0 respostas fora da regra; 0 respostas 201 sem `/sell` 201 |
| P5 (bônus exatamente uma vez) | crash p=1 desligado depois; pausa de 30 s do Fidelity; reinício do IMDTravel com 6 pendências; as 3 combinações | 7 | 0 duplicatas; ver a seção 4 |
| P6 (dado guardado dentro da idade) | tempo 1 8 com cache; resposta p=1; idade usada | 3 | idade máxima usada: voo 37 s (≤ 3600), taxa 40 s (≤ 60) |
| P7 (disjuntor) | tempo, omissão, resposta, crash: corta, responde rápido, volta sozinho | 12 | volta ao normal em até 3,5 s depois de a dependência voltar |

## 3. P7: chamadas que a dependência recebe sem × com disjuntor

Falha persistente com `p=1`, 15 compras (uma por segundo) e mais 30 s com a falha ligada, medida pelo
[`persistente.sh`](../parte2/scripts/persistente.sh). "Sem disjuntor" é o mesmo código com
`CB_ENABLED=false`, medido na etapa de desenvolvimento (`tests/parte2-dev/IMD06/persistente-*`). A
coluna "rodada final" é a do `testes-propriedades.sh` desta pasta (`propriedades/p7-*.txt`).

| Falha | Contagem | Sem disjuntor (IMD06) | Com disjuntor (IMD06) | Com disjuntor (rodada final) |
|---|---|---|---|---|
| tempo 1 8 | `/flight` recebidos | 17 em 59 s (17,3/min) | 5 em 55 s (5,5/min) | 5 em 56 s (5,4/min) |
| omissão | `/sell` recebidos (= assentos vendidos às cegas) | 15 em 50 s (18,0/min) | 6 em 53 s (6,8/min) | 6 em 53 s (6,8/min) |
| resposta | `/convert` recebidos (compras + refresh) | 40 em 51 s (47,1/min) | 6 em 50 s (7,2/min) | 6 em 50 s (7,2/min) |
| crash | crashes do Fidelity | 12 em 116 s (6,2/min) | 3 em 81 s (2,2/min) | 2 em 51 s (2,4/min) |

Na rodada final, com o disjuntor aberto, as compras recusadas responderam em 14–20 ms (omissão: 500
sem vender) ou em até 949 ms (as outras, que seguem com o dado guardado). Depois de desligar a falha,
sem reiniciar o IMDTravel, as compras voltaram a 201 sem degradação 0,5 s (tempo, omissão, resposta) e
3,5 s (crash) depois de a dependência voltar.

## 4. P5: entradas no Fidelity por cid

Contadas com `pontos_por_cid` (o mesmo do [`pontos-por-cid.sh`](../parte2/scripts/pontos-por-cid.sh))
depois de o outbox esvaziar.

| Situação | Compras 201 | Entradas no `/points` | cids com 1 entrada | Duplicados |
|---|---|---|---|---|
| `cenario.sh crash` (p=1), depois de desligar a falha (`crash-bonus-depois.txt`) | 5 | 5 | 5 | 0 |
| crash p=1, 8 compras, falha desligada sem reiniciar o IMDTravel (`propriedades/crash.pontos.json`) | 8 | 8 | 8 | 0 |
| Fidelity pausado 30 s com 30 compras (`propriedades/pausa-fidelity.pontos.json`) | 30 | 30 | 30 | 0 |
| IMDTravel reiniciado com 6 pendências e o Fidelity pausado (`propriedades/reinicio.pontos.json`) | 6 | 6 | 6 | 0 |
| tempo + resposta + crash, 12 compras (`propriedades/c-tempo-resposta-crash.pontos.json`) | 12 | 12 | 12 | 0 |
| omissão + crash, 12 compras: 5×200 e 7×500, sem venda confirmada (`propriedades/c-omissao-crash.pontos.json`) | 0 | 0 | – | 0 |
| Fidelity pausado ~60 s com 3 compras (`pausa-fidelity.txt`) | 3 | 3 | 3 | 0 |

## 5. Outras verificações

- **`./testes.sh --reiniciar`:** 40 passaram, 0 falharam (`testes-sh-reiniciar.txt`).
- **`./testes.sh --com-falhas`:** 41 passaram, 2 falharam (`testes-sh-com-falhas.txt`). As 2 falhas são
  da seção 7 (Fidelity parado) e são esperadas pelo desenho: a compra agora é 201 `bonus-pending` em vez
  de 500, e a venda confirmada aparece em `/sales` (+1 linha). Ver o
  [docs/parte2.md](../../docs/parte2.md#7-comportamentos-esperados-que-parecem-defeito).
- **A BASELINE continua funcionando:** a tag subida num worktree separado passa no `testes.sh`
  ([`baseline-ainda-funciona/`](baseline-ainda-funciona/)).
- `sales-final.json`: retrato do `GET /sales` no fim das medições.

O histórico de desenvolvimento (etapas IMD03 a IMD07, inclusive a primeira rodada do
`testes-propriedades.sh`, que tinha dois defeitos no próprio script) fica em [`tests/parte2-dev/`](../parte2-dev/).
