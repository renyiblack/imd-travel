# IMDTravel

Projeto da disciplina de Tolerância a Falhas (DIMAp/UFRN). Implementação própria do
**IMDTravel**, o orquestrador de compra de passagens. AirlinesHub, Exchange e Fidelity
são serviços externos ("caixas-pretas"), usados a partir das imagens publicadas no Docker Hub.

| Versão | Tag | O que é |
|---|---|---|
| Parte 1 | `BASELINE` | O IMDTravel sem nenhum mecanismo de tolerância a falhas (seções abaixo de "Parte 1"). |
| Parte 2 | `FAULT-TOLERANT` | As dependências passam a falhar, e o IMDTravel tolera essas falhas: **[docs/parte2.md](docs/parte2.md)**. |
| Parte 3 | (as duas) | As duas tags executadas e comparadas com as quatro falhas ligadas: **[docs/parte3/relatorio.pdf](docs/parte3/relatorio.pdf)** e [`evidencias/`](evidencias/). |

## Equipe

- Victor Morais ([@renyiblack](https://github.com/renyiblack))
- Arthur Vinicius ([@arthurvgcs](https://github.com/arthurvgcs))

## Parte 3 — explicar e demonstrar (as duas tags, com as quatro falhas ligadas)

- **Relatório (slides em PDF):** [docs/parte3/relatorio.pdf](docs/parte3/relatorio.pdf). A fonte é
  `docs/parte3/relatorio.src.html`, e `./docs/parte3/gerar.sh` refaz o HTML e o PDF. Os trechos de código
  vêm direto da tag FAULT-TOLERANT, e as tabelas e os logs vêm de `evidencias/saidas/`.
- **Vídeo:** [pasta no Google Drive](https://drive.google.com/drive/folders/15Z5MACSqiEIqoDTd6tH9g3i6ZODoRWgq?usp=sharing) (roteiro em [docs/parte3/roteiro-video.md](docs/parte3/roteiro-video.md)).
- **Scripts e saídas:** [`evidencias/`](evidencias/). Nenhum código do IMDTravel mudou: as duas versões
  são executadas a partir das próprias tags.

### Como rodar contra cada versão

Requer `git`, Docker com `docker compose` v2, `curl`, `jq` e o GNU `date` (Linux, ou Git Bash no
Windows). As portas 8080 (BASELINE) e 8081 (FAULT-TOLERANT) precisam estar livres. Rode a partir da raiz do
repositório:

```bash
./evidencias/executar.sh BASELINE         # uma execução da tag BASELINE
./evidencias/executar.sh FAULT-TOLERANT   # a mesma execução, contra a tag FAULT-TOLERANT
./evidencias/rodada.sh 3                  # a rodada oficial: B1 F1 B2 F2 B3 F3 + RESUMO.md + trechos
```

As duas versões podem rodar ao mesmo tempo, em dois terminais: cada uma tem o seu projeto compose e a sua
porta. A rodada oficial roda uma de cada vez, para que uma não dispute CPU com a outra.

Trocar de versão é só trocar o argumento. Para cada execução, o `executar.sh`:

1. extrai o código da tag com `git archive`, sem mexer na árvore de trabalho nem nas tags;
2. roda `docker compose down -v`, para recriar as dependências e esvaziar o registro de vendas;
3. sobe a versão com o `docker-compose.yml` **da própria tag** mais
   [`evidencias/compose.falhas.yml`](evidencias/compose.falhas.yml). Esse override fixa nas duas versões as
   mesmas imagens de dependência (tag `parte2`) e as mesmas `FAULT_*`, e não toca o serviço `imdtravel`;
4. dispara 150 compras, uma a cada 500 ms, sem esperar a anterior, em rodízio pelos 21 pares
   (voo, dia), com um usuário novo;
5. consulta o `GET /status` a cada 2 s e espera um **assentamento de 120 s** com as falhas ainda
   ligadas;
6. coleta `/sales`, `/points`, o estoque e os logs JSON dos quatro serviços, roda `down -v` e calcula
   as métricas com o [`medir.sh`](evidencias/medir.sh). As regras das métricas ficam em
   [`metricas.jq`](evidencias/metricas.jq) e são as mesmas para as duas versões.

A saída fica em `evidencias/saidas/<data>/<versao>-<n>/`, ou na pasta dada como segundo argumento. O `extrair-trechos.sh <pasta>` separa um trecho
de log por mecanismo (`trechos/Mxx-*.txt`), e o `resumo.sh <pasta>` monta a tabela comparativa.

### Parâmetros usados ([`evidencias/falhas.env`](evidencias/falhas.env), os mesmos nas duas versões)

| Falha | Endpoint | `p` | `ttlSec` |
|---|---|---:|---:|
| Tempo | `GET /flight` (AirlinesHub) | 0,05 | 6 |
| Omissão | `POST /sell` (AirlinesHub) | 0,05 | 4 |
| Resposta | `GET /convert` (Exchange) | 0,25 | 0 |
| Crash | `POST /bonus` (Fidelity) | 0,05 | 5 |

A carga é de 150 compras, uma a cada 500 ms, com `curl --max-time 60` e assentamento de 120 s. Os valores
de `p` e `ttlSec` saíram de uma calibração, guardada em
[`evidencias/calibracao/`](evidencias/calibracao/). Nela, com `p`=0,03 a Omissão e o Crash abriram só duas
janelas cada, e por isso esses dois passaram a 0,05. Os parâmetros do IMDTravel são os da própria tag
(ver a Parte 2).

### Resultado (mediana de 3 execuções de cada versão)

Tabela completa, com cada execução, em
[`evidencias/saidas/2026-12-12/RESUMO.md`](evidencias/saidas/2026-12-12/RESUMO.md). Calibração e execuções
na mesma máquina: Windows 11 com Docker Desktop (WSL2), com 8 CPUs e 12 GB para o Docker.

| Métrica (150 compras por execução) | BASELINE | FAULT-TOLERANT |
|---|---:|---:|
| Concluídas (201) / 201 com valor válido | 73 / 53 | 64 / 64 |
| 200 `sale-unconfirmed` / 500 / sem resposta | 0 / 77 / 0 | 21 / 65 / 0 |
| Tempo médio / p95 / máximo (s) | 2,80 / 6,85 / 10,08 | 0,65 / 2,52 / 2,54 |
| Compras acima do prazo total (5 s) | **29** | **0** |
| Vendas com valor inválido em `/sales` | **18** | **0** |
| Assentos consumidos / sem venda registrada | 142 / **67** | 85 / **0** |
| Bônus devidos × creditados (duplicados) | 113 × 73 (0) | 64 × 64 (0) |

A FAULT-TOLERANT não viola nenhuma propriedade nas três execuções. O que não melhorou, e por quê, está
no relatório. O principal ponto: com o disjuntor `airlineshub-sell` aberto por 10 s depois de cada janela
de Omissão, a FT devolve 500 rápidos, **sem vender**, e por isso conclui menos 201 que a BASELINE em duas
das três execuções.

## Parte 2 — tolerância a falhas (tag FAULT-TOLERANT)

Esta seção traz o que a especificação pede no README: a resposta da compra com os valores de
`degradations`, como subir, como rodar os testes que demonstram as propriedades, os parâmetros com a
justificativa de cada um e a tabela de rastreabilidade. As estratégias em detalhe, os resultados, os
comportamentos esperados que parecem defeito e as limitações conhecidas estão em
**[docs/parte2.md](docs/parte2.md)**.

Em resumo:

- **Prazo total de 4,5 s** por compra, com timeout por chamada (P1).
- **Taxa validada** em [5,0 ; 6,0], com nova tentativa e último valor bom persistido (P2, P6).
- **`/sell` nunca repetido**: se não responde, a compra é **200 `sale-unconfirmed`** (P3, P4).
- **Bônus por outbox persistente**, reconciliado pelo cid no Fidelity: exatamente uma vez (P5).
- **Cache do preço do voo** por (voo, dia), persistido (P6).
- **Um disjuntor por dependência**: falha rápida e volta sozinha (P7).
- **`GET /status`**: o estado dos mecanismos de tolerância (disjuntores, bônus pendentes, idade da
  taxa guardada, preços em cache), ver [docs/parte2.md](docs/parte2.md#outros-endpoints).

### Resposta da compra: `degraded` e `degradations`

| Resposta | Quando | Corpo |
|---|---|---|
| **`201`** | A venda foi **confirmada** pelo AirlinesHub (`/sell` respondeu 201). | Os campos da Parte 1 (`transactionId`, `flight`, `day`, `user`, `valueUSD`, `valueBRL`, `rate`, `rateAsOf`, `bonus`) + `degraded` + `degradations`. |
| **`200`** | O `/sell` foi enviado e a resposta não veio: **não se sabe** se o assento foi vendido. | Os mesmos campos, com `transactionId: null`, `degraded: true` e `sale-unconfirmed` em `degradations`. |
| `400` / `404` / `409` | Como na Parte 1 (pedido inválido, par desconhecido, esgotado). | `{ error }` |
| **`500`** | A compra não pôde ser feita **e nenhum assento foi vendido** (o `/sell` não foi enviado). | `{ error: "dependency-failure", detail }`, com o motivo legível (ex.: `disjuntor airlineshub-sell aberto: dependência em quarentena por mais 4179 ms`). |

`degraded` é `true` sempre que `degradations` não está vazia. Os valores possíveis de
`degradations` são estes quatro, e se combinam na ordem em que aconteceram (ex.:
`["flight-cached", "rate-cached", "bonus-pending"]`):

| Código | Quando aparece | O que significa para o cliente |
|---|---|---|
| `flight-cached` | O `/flight` não respondeu a tempo, falhou ou está com o disjuntor aberto, e há preço guardado para o par (voo, dia) com até `FLIGHT_CACHE_MAX_AGE_SEC`. | O preço veio do cache. O preço do catálogo é determinístico, então é o mesmo valor. |
| `rate-cached` | O `/convert` falhou, mandou taxa inválida (fora de [5,0 ; 6,0] ou não numérica) mesmo depois da nova tentativa, ou está com o disjuntor aberto, e há um último valor bom com até `RATE_MAX_AGE_SEC`. | `rate` e `rateAsOf` são o último valor bom (o `rateAsOf` mostra a idade). |
| `sale-unconfirmed` | O `/sell` foi enviado e a resposta não veio (timeout, conexão fechada). **Só com 200.** | A venda pode ou não ter acontecido. O `/sell` **não é repetido**, e nenhum bônus é creditado. Fica em `/sales` como `unconfirmed`. |
| `bonus-pending` | A venda foi confirmada, mas o `/bonus` falhou, não respondeu ou está com o disjuntor aberto. | O bônus **vai ser creditado**, exatamente uma vez, quando o Fidelity voltar (outbox). |

### Como subir e testar

```
docker compose up -d --build --wait     # IMDTravel (imagem local imdtravel-imdtravel:parte2) + dependências parte2
curl -s http://localhost:8080/health
docker compose down                     # para (vendas, caches e outbox ficam no volume sales-data)
docker compose down -v                  # para e apaga o volume
```

As dependências usam as imagens `parte2` do Docker Hub (`gibeonufrn/imdtravel-*:parte2`). As oito
variáveis do modelo de falhas ficam no [`docker-compose.yml`](docker-compose.yml), todas com
padrão `0` (sem falha):

| Serviço | Variáveis | Falha |
|---|---|---|
| AirlinesHub | `FAULT_FLIGHT_P`, `FAULT_FLIGHT_TTL_SEC` | Tempo no `GET /flight` |
| AirlinesHub | `FAULT_SELL_P`, `FAULT_SELL_TTL_SEC` | Omissão no `POST /sell` |
| Exchange | `FAULT_CONVERT_P`, `FAULT_CONVERT_TTL_SEC` | Resposta no `GET /convert` |
| Fidelity | `FAULT_BONUS_P`, `FAULT_BONUS_TTL_SEC` | Crash no `POST /bonus` |

Para ligar uma falha à mão: `FAULT_SELL_P=1 FAULT_SELL_TTL_SEC=5 docker compose up -d --wait airlineshub`.

#### Os testes

| Comando | O que faz | Tempo |
|---|---|---|
| `./testes.sh --reiniciar` | Verificação funcional da disciplina (Parte 1), sem falhas: 40/40. | ~15 s |
| `./testes.sh --com-falhas` | Inclui a seção 7 (Fidelity parado): 41/43, ver a [seção 7](docs/parte2.md#7-comportamentos-esperados-que-parecem-defeito). | ~1 min |
| `./cenario.sh <falha> [p] [ttl] [compras]` | Script da disciplina: liga uma falha, dispara compras e faz o balanço. | ~40 s |
| [`tests/parte2/testes-propriedades.sh`](tests/parte2/testes-propriedades.sh) `[P1 … P7 C]` | **Testes das propriedades P1–P7 e das combinações de falhas**: cada teste afirma um critério objetivo e imprime APROVADO/REPROVADO; código de saída ≠ 0 se algum reprovar. Sem argumento, roda tudo. | ~21 min (tudo) |
| `docker compose build imdtravel` | Roda os 124 testes unitários (`src/test`) no build da imagem (ou `mvn test`, com Java 21 e Maven locais). | ~1 min |

Os scripts de medição em [`tests/parte2/scripts/`](tests/parte2/scripts/) (todos com ajuda na
primeira linha; rodam de qualquer pasta):

| Script | Para quê |
|---|---|
| `rodar-cenario.sh <nome> <args do cenario.sh>` | Roda o `cenario.sh` guardando a saída e os logs filtrados (usado nas evidências). |
| `persistente.sh <falha> [p] [ttl] [compras]` | Falha persistente (P7): chamadas que a dependência recebe, disjuntores e volta ao normal **sem** reiniciar o IMDTravel. `CB_ENABLED=false` mede "sem disjuntor". |
| `pausa.sh <svc> [voo]` | Dependência pausada (`docker compose pause`) com compras contínuas, balanço e bônus por cid. |
| `cenario-combinado.sh` | O `cenario.sh` com uma falha extra (`FALHAS_EXTRA`). |
| `chamadas-por-dependencia.sh <svc> <desde> <ate>` | Requisições recebidas por um serviço num intervalo, por caminho e por minuto. |
| `pontos-por-cid.sh <user>` | Entradas do Fidelity de um usuário, contadas por cid (prova do "exatamente uma vez"). |

### Parâmetros

Todos ficam no [`docker-compose.yml`](docker-compose.yml) (serviço `imdtravel`), com o padrão
abaixo. As justificativas citam medições feitas no desenvolvimento (`tests/parte2-dev/`).

| Variável | Padrão | Justificativa |
|---|---|---|
| `PURCHASE_DEADLINE_MS` | 4500 | O P1 mede 5000 ms no cliente. Os 500 ms restantes cobrem o que o IMDTravel não mede: fila do Tomcat antes do filtro, serialização e rede. Maior resposta medida sob qualquer falha: 3,34 s. |
| `CALL_MARGIN_MS` | 100 | Reserva, depois de cada chamada, para o trabalho local seguinte (cálculo, gravação com `SYNC`, resposta). Medido: 5–20 ms; 100 ms dão cerca de 5× de folga. |
| `CONNECT_TIMEOUT_MS` | 300 | Na rede do compose, a conexão é sub-milissegundo, e a recusada é imediata (3–12 ms no crash). Também é o mínimo para iniciar qualquer chamada. |
| `FLIGHT_TIMEOUT_MS` | 800 | 8× o máximo observado sem falha (101 ms). |
| `CONVERT_TIMEOUT_MS` | 500 | Cerca de 7× o máximo observado (74 ms). Errar para baixo é barato: há o último valor bom. |
| `SELL_TIMEOUT_MS` | 2500 | O `/sell` legítimo leva 300–900 ms (máximo 922 ms). 2,7× de folga, para não declarar `sale-unconfirmed` numa venda lenta mas normal. |
| `SELL_MIN_BUDGET_MS` | 1500 | O `/sell` só começa com ao menos 1,5 s (mais de 1,5× o máximo legítimo): uma venda que começa tem chance real de ser confirmada. Sem isso, 500 rápido sem vender. |
| `BONUS_TIMEOUT_MS` | 500 | Cerca de 4× o máximo observado (127 ms). A falha do `/bonus` não derruba a compra, então pode ser curto. |
| `RATE_MIN` / `RATE_MAX` | 5.0 / 6.0 | A faixa da spec (P2), igual a `EXCHANGE_MIN`/`MAX`. |
| `CONVERT_RETRIES` | 1 | Com `ttl 0`, cada chamada é sorteada de novo: uma nova tentativa recupera quando `p < 1`. Custo medido: 5–30 ms. Só se sobrar o orçamento do `/sell`. |
| `RATE_MAX_AGE_SEC` | 60 | Cobre uma sequência de 20 compras (até cerca de 45 s) com erro de taxa de até cerca de 1,8% (o Exchange varia até 0,3% a cada 10 s). |
| `RATE_REFRESH_SEC` | 5 | Metade do tick do Exchange (10 s): o valor guardado nunca fica mais de um tick atrás. |
| `FLIGHT_CACHE_MAX_AGE_SEC` | 3600 | O preço do catálogo é determinístico; 1 h cobre uma sessão de testes inteira. |
| `FLIGHT_FILL_MAX_WAIT_MS` | 15000 | Maior que a janela de Tempo dos cenários (no `tempo 1 8`, o preenchimento levou 7,2 s) e limitado, para não segurar threads. |
| `BONUS_RETRY_MS` | 150 | Espera entre rodadas do worker. O `cenario.sh crash` conta os pontos cerca de 1 s depois do retorno do Fidelity; uma consulta a um Fidelity fora do ar é recusada em 1–3 ms. |
| `BONUS_RETRY_MAX_MS` | 300 | Teto da espera crescente com o Fidelity fora: o retorno é notado em até 300 ms. |
| `BONUS_SETTLE_MS` | 400 | Distância mínima entre as duas consultas sem o cid antes de reenviar um POST que pode estar em voo. Na pausa, o POST represado é processado cerca de 70 ms depois do `unpause`: cerca de 6× de margem. |
| `BONUS_RETRY_TIMEOUT_MS` | 1000 | Timeout das chamadas do worker: `/points` leva cerca de 4 ms e `/bonus` até 127 ms. |
| `CB_ENABLED` | true | `false` só para medir "sem disjuntor". |
| `CB_SLIDING_WINDOW` | 4 | Janela curta: o disjuntor reage dentro de uma rodada de 5 compras do `cenario.sh`. |
| `CB_MIN_CALLS` | 3 | Abre na 3ª falha: no Tempo, depois das compras 1–3; na Omissão, depois do 3º `/sell` sem resposta; na Resposta, em menos de 2 compras (2 tentativas cada). |
| `CB_FAILURE_RATE_PCT` | 50 | Com janela 4, 2 falhas em 4 abrem; uma falha isolada não abre. |
| `CB_OPEN_MS` | 10000 | Uma chamada de teste a cada 10 s: `/flight` sob Tempo recebeu 5 chamadas em 55 s, contra 17 sem disjuntor. É também o pior caso de volta ao normal (medido de 0 a 8,7 s). |
| `CB_FIDELITY_OPEN_MS` | 30000 | Sob Crash `p=1`, cada teste com `/bonus` derruba o Fidelity por 10 s. Com 30 s: 3 crashes em 81 s (2,2/min), contra 12 em 116 s (6,2/min) sem disjuntor. |
| `CB_HALF_OPEN_CALLS` | 1 | Uma chamada de teste: sucesso fecha, falha reabre. |

### Rastreabilidade

Os padrões são os do catálogo de *Patterns for Fault Tolerant Software* (Hanmer, 2007). Os testes
`Px.*` são os do [`testes-propriedades.sh`](tests/parte2/testes-propriedades.sh); os unitários
ficam em `src/test/java/br/ufrn/imd/imdtravel/`.

| Falha tolerada | Estratégia | Padrão do catálogo | Onde no código | Teste que demonstra |
|---|---|---|---|---|
| **P1** (Tempo, Omissão, pausa) | Prazo global de 4,5 s e timeout por chamada, limitado pelo restante do prazo | Watchdog; Realistic Threshold | `prazo/Prazo`, `client/Chamadas`, `client/TimeoutPorChamadaRequestFactory` | `PrazoTest`, `ChamadasTest`, `CompraServiceTest.depoisDoPrazoNenhumaChamadaComeca`; `P1.*` (tempo 1 8, omissão, crash, resposta, pausas de 30 s) |
| **P1, P3, P4** (todas) | Ponto único de classificação de falhas (enviada ou não, com ou sem resposta) | Error Containment Barrier | `client/Chamadas`, `client/TipoFalha`, `client/FalhaDependenciaException` | `TipoFalhaTest`, `ChamadasTest.cancelamentoNoTimeoutViraFalhaClassificada`; `P4.*` |
| **P3, P4** (Omissão) | `/sell` nunca repetido; 200 `sale-unconfirmed` honesto | Limit Retries | `compra/CompraService` (`vendaNaoConfirmada`) | `CompraServiceTest.sellSemRespostaViraVendaNaoConfirmadaSemRepetirESemBonus`; `P3.omissao`, `P4.omissao`, `P4.omissao.200` |
| **P2** (Resposta) | Validação da taxa (número JSON em [5,0 ; 6,0]) antes de qualquer uso | Complete Parameter Checking | `taxa/ValidadorTaxa`, `taxa/ServicoTaxa` | `ValidadorTaxaTest`, `ServicoTaxaTest`; `P2.resposta1`, `P2.resposta05` |
| **P2, P6** (Resposta com `p<1`) | Nova tentativa do `/convert` | Riding Over Transients | `taxa/ServicoTaxa` | `ServicoTaxaTest.taxaRejeitadaGanhaUmaNovaTentativa`, `semPrazoParaANovaTentativaNaoRepete`; `P2.resposta05` |
| **P6** (Tempo, Resposta) | Último valor bom da taxa e cache do preço, persistidos em `/data` com gravação atômica | Checkpoint; Remote Storage | `taxa/UltimaTaxaBoa`, `voo/CacheVoos`, `voo/ServicoVoo`, `persistencia/ArquivoAtomico` | `UltimaTaxaBoaTest`, `CacheVoosTest`, `ServicoVooTest`; `P6.tempo18`, `P6.resposta1`, `P6.idade` |
| **P4** (todas) | Degradação declarada na resposta e em `/sales` | Marked Data | `compra/Degradacao`, `compra/RespostaCompra`, `vendas/VendaRegistrada` | `RespostaCompraTest`, `CompraServiceTest.flightETaxaDoCacheEBonusPendenteAparecemJuntos`; `P4.*` |
| **P7** (falha persistente) | Disjuntor por dependência (quarentena, contagem de falhas na janela) | Quarantine; Leaky Bucket Counter | `client/Disjuntores`, `client/Chamadas`, `client/DisjuntorAbertoException` | `DisjuntoresTest`, `ServicoTaxaDisjuntorTest`, `ServicoVooDisjuntorTest`, `EntregadorBonusDisjuntorTest`, `CompraServiceTest.sellEmQuarentenaFalhaRapidoSemVender`; `P7.*.cortou`, `P7.*.rapida`, `P7.*.voltou` |
| **P5** (Crash, Fidelity pausado) | Outbox do bônus com reenvio assíncrono por um único worker | Deferrable Work; Roll-Forward | `bonus/OutboxBonus`, `bonus/EntregadorBonus`, `bonus/Pendencia` | `OutboxBonusTest`, `EntregadorBonusTest`, `CompraServiceTest.fidelityForaViraBonusPendenteComAVendaJaGravada`; `P4.crash.201`, `P5.crash`, `P5.reinicio.*` |
| **P5** (bônus em voo) | Reconciliação do bônus pelo cid no `/points`, com assentamento antes de reenviar | Routine Audits | `bonus/EntregadorBonus` | `EntregadorBonusTest.cidJaNoFidelityEhReconciliadoSemPost`, `postAntigoProcessadoDuranteOAssentamentoNaoDuplica`; `P5.pausa-fidelity`, `P5.c-*` |
| **P1–P5** (falhas combinadas) | Todas as acima ao mesmo tempo | — | — | `C`: `P1/P2/P3/P4/P5.c-tempo-resposta`, `c-omissao-crash`, `c-tempo-resposta-crash` |

### Resultado

Mesmos cenários da BASELINE, mesmas imagens das dependências:

| Cenário | BASELINE | FAULT-TOLERANT |
|---|---|---|
| tempo 1 8 | 201 em até **9,05 s** | 201 `flight-cached` em até 1,64 s |
| omissão | **500 com o assento vendido** e nenhuma venda registrada | 200 `sale-unconfirmed`, venda registrada como `unconfirmed` |
| resposta (20 compras) | 17 vendas com **taxa inválida gravada** | 20×201 `rate-cached`, nenhuma taxa inválida |
| crash | **500 com o assento vendido**, nenhum bônus | 201 `bonus-pending`; cada bônus creditado uma vez quando o Fidelity volta |
| dependência pausada | **sem resposta em 60 s** | resposta em até 3,34 s |

[`testes-propriedades.sh`](tests/parte2/testes-propriedades.sh): **49 de 49 aprovados**.

As evidências finais estão em [`tests/parte2-fault-tolerant/`](tests/parte2-fault-tolerant/RESUMO.md),
as medições da BASELINE em [`tests/parte2-baseline/`](tests/parte2-baseline/RESUMO.md) e o
histórico de desenvolvimento (etapas IMD03 a IMD06) em [`tests/parte2-dev/`](tests/parte2-dev/).

## Parte 1 (BASELINE)

O conteúdo abaixo descreve a Parte 1, como entregue na tag `BASELINE`. Aquela versão **não tem
nenhum mecanismo de tolerância a falhas**, por requisito: nenhum timeout configurado, nenhuma
repetição, nenhum caminho alternativo, cache ou valor padrão. Falha de dependência vira 500.
Na Parte 2, o contrato da compra e o `/health` ganharam campos novos (ver [docs/parte2.md](docs/parte2.md#2-contrato-da-compra)).

### Linguagem e framework

- **Java 21** com **Spring Boot 3.4** (Spring MVC, Tomcat embutido).
- Chamadas de saída com o **`RestClient`** do Spring, criado com `RestClient.builder()` sem
  nenhuma configuração de timeout, ou seja, o padrão da biblioteca. Com o JDK 21 no classpath, o
  `RestClient` usa o `java.net.http.HttpClient`, que não tem timeout de leitura por padrão.
- Build com Maven dentro do container (`Dockerfile` multi-stage): não é preciso ter Java
  instalado na máquina.

### Como executar

```
docker compose up -d --build --wait     # sobe os quatro serviços
curl http://localhost:8080/health
./testes.sh                             # verificação funcional (~10 s)
./testes.sh --com-falhas                # inclui o Fidelity parado (pode levar minutos)
docker compose down                     # para (o registro de vendas fica no volume)
docker compose down -v                  # para e apaga o registro de vendas
```

Só o IMDTravel expõe porta (`8080`). Os outros três ficam na rede interna `interna`:
`docker compose exec airlineshub curl -s localhost:8080/health`.

### O que o IMDTravel faz

`POST /buyTicket` com `{ flight, day, user }` executa, em ordem e de forma síncrona:

| Nº | Chamada | Para quê |
|---|---|---|
| 1 | `GET /flight` → AirlinesHub | preço em dólar e assentos |
| 2 | `GET /convert` → Exchange | taxa de câmbio |
| 3 | `POST /sell` → AirlinesHub | consome o assento (irreversível) |
| 4 | `POST /bonus` → Fidelity | credita a parte inteira do preço em dólar |

| Resposta | Quando |
|---|---|
| `201` `{ transactionId, flight, day, user, valueUSD, valueBRL, rate, rateAsOf, bonus }` | compra concluída |
| `400` `{ error: "invalid-request" }` | campo faltando ou vazio, `day` fora do formato `aaaa-mm-dd`, JSON malformado |
| `404` `{ error: "not-found" }` | o AirlinesHub não conhece o par (voo, dia) |
| `409` `{ error: "sold-out" }` | o `/sell` respondeu 409 |
| `500` `{ error: "dependency-failure" }` | qualquer outra falha de dependência |

`valueBRL = valueUSD × rate`, com 2 casas (arredondamento comercial).

Outros endpoints:
- `GET /sales`: o registro local de vendas, um arquivo JSON Lines (`/data/sales.jsonl`) no
  volume nomeado `sales-data`. Cada linha tem `correlationId`, `transactionId`, `flight`, `day`,
  `user`, `valueUSD`, `valueBRL`, `rate` e `ts`.
- `GET /health`: `200 { status: "ok", uptimeS }`. Verifica de fato o registro de vendas
  (arquivo presente, leitura e escrita permitidas, espaço livre no volume); se algo falhar,
  devolve `503 { status: "down", uptimeS, reason }`.

### Instrumentação

- **Correlação**: o `X-Correlation-Id` do cliente é aproveitado, ou um UUID é gerado. Ele é
  devolvido no cabeçalho da resposta, propagado nas quatro chamadas de saída e gravado em
  cada linha de log e no `/sales`.
- **Log estruturado**: um objeto JSON por linha na saída padrão, sempre com `ts`, `svc`, `cid`,
  `event` e `ms`. Inclusive os logs do Spring/Tomcat saem como JSON (`event: "framework"`).

| Evento | Campos extras |
|---|---|
| `requisicao.recebida` | `method`, `path` |
| `chamada.enviada` | `dep`, `method`, `path` |
| `chamada.respondida` | `ms`, `dep`, `status` |
| `chamada.falhou` | `ms`, `dep`, `erro` |
| `compra.concluida` | `ms`, `transactionId`, `flight`, `day`, `valueBRL` |
| `compra.rejeitada` | `motivo` (`invalid-request`, `not-found`, `sold-out`) |
| `compra.falhou` | `erro` |
| `resposta.enviada` | `ms`, `method`, `path`, `status` |

O `/health` só aparece no log quando a resposta não é 200.

```
docker compose logs --no-log-prefix imdtravel | jq -c 'select(.cid=="meu-cid") | {event,ms,dep,status}'
```

### Catálogo de voos usado

O padrão do AirlinesHub: 3 voos × 7 dias (2026-12-01 a 2026-12-07), 20 assentos por par.

| Voo | Preço em 2026-12-01 | Acréscimo por dia | Preço em 2026-12-07 |
|---|---|---|---|
| IMD100 | US$ 350,50 | US$ 12,25 | US$ 424,00 |
| IMD200 | US$ 420,50 | US$ 12,25 | US$ 494,00 |
| IMD300 | US$ 510,50 | US$ 12,25 | US$ 584,00 |

Taxa de câmbio inicial 5,50, variando até ±0,3% a cada 10 s, dentro de 5,00 a 6,00.
Tudo configurável por variáveis de ambiente no [`docker-compose.yml`](docker-compose.yml).

### Testes realizados

- **Unitários** (`src/test`, rodam no build da imagem): cálculo de `valueBRL` e do bônus,
  validação do pedido.
- **Funcionais** ([`testes.sh`](testes.sh), fornecido pela disciplina): `/health` dos quatro
  serviços; compra completa (9 campos, cálculo, estoque −1, linha no `/sales`, bônus no
  Fidelity com o mesmo cid); cid gerado; preço determinístico; pedidos inválidos (400/404)
  sem efeito colateral; 25 compras simultâneas para 20 assentos (20 × 201, 5 × 409, estoque 0).
- **Falha** (`./testes.sh --com-falhas`): com o Fidelity parado, a compra devolve **500**
  depois de cerca de **70 s**. **O assento foi consumido** e **nenhuma venda foi registrada**: a falha
  acontece depois do passo irreversível.

Resultado: **43 passaram, 0 falharam**. As evidências estão em [`tests/`](tests/).

### Estrutura

| Caminho | Conteúdo |
|---|---|
| `src/main/java/.../compra/` | `CompraService` (as quatro chamadas), pedido, resposta, cálculo |
| `src/main/java/.../client/` | `RestClient` de cada dependência e o interceptor de correlação/log |
| `src/main/java/.../vendas/` | Registro local de vendas (JSON Lines no volume) |
| `src/main/java/.../web/` | Controller, filtro de correlação, tradução de erros |
| `src/main/java/.../log/` | Formatador de log JSON |
| `tests/` | Evidências: saída do `testes.sh` e logs |
