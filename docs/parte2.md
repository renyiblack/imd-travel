# IMDTravel — Parte 2 (FAULT-TOLERANT)

Na Parte 2, as três dependências (AirlinesHub, Exchange e Fidelity) passam a falhar, com o modelo de
falhas da disciplina ([FALHAS.md](https://github.com/gibeonufrn/projeto-tolerancia/blob/main/FALHAS.md)),
e o IMDTravel passa a ser tolerante a essas falhas. Os serviços externos não mudaram. Só o
IMDTravel mudou.

- **Tag `BASELINE`** (`624e47d`): a Parte 1, sem nenhuma proteção. Ela continua de pé e funcionando
  (ver [Resultados](#6-resultados)).
- **Tag `FAULT-TOLERANT`**: esta versão.

Sumário: [1. Como subir e testar](#1-como-subir-e-testar) ·
[2. Contrato da compra](#2-contrato-da-compra) · [3. Estratégias](#3-estratégias) ·
[4. Parâmetros](#4-parâmetros) · [5. Rastreabilidade](#5-rastreabilidade) ·
[6. Resultados](#6-resultados) · [7. Comportamentos esperados que parecem defeito](#7-comportamentos-esperados-que-parecem-defeito) ·
[8. Limitações conhecidas](#8-limitações-conhecidas)

## 1. Como subir e testar

```
docker compose up -d --build --wait     # IMDTravel (imagem local imdtravel-imdtravel:parte2) + dependências parte2
curl -s http://localhost:8080/health
docker compose down                     # para (vendas, caches e outbox ficam no volume sales-data)
docker compose down -v                  # para e apaga o volume
```

As dependências usam as imagens `parte2` do Docker Hub (`gibeonufrn/imdtravel-*:parte2`). As oito
variáveis do modelo de falhas ficam no [`docker-compose.yml`](../docker-compose.yml), todas com
padrão `0` (sem falha):

| Serviço | Variáveis | Falha |
|---|---|---|
| AirlinesHub | `FAULT_FLIGHT_P`, `FAULT_FLIGHT_TTL_SEC` | Tempo no `GET /flight` |
| AirlinesHub | `FAULT_SELL_P`, `FAULT_SELL_TTL_SEC` | Omissão no `POST /sell` |
| Exchange | `FAULT_CONVERT_P`, `FAULT_CONVERT_TTL_SEC` | Resposta no `GET /convert` |
| Fidelity | `FAULT_BONUS_P`, `FAULT_BONUS_TTL_SEC` | Crash no `POST /bonus` |

Para ligar uma falha à mão: `FAULT_SELL_P=1 FAULT_SELL_TTL_SEC=5 docker compose up -d --wait airlineshub`.

### Os testes

| Comando | O que faz | Tempo |
|---|---|---|
| `./testes.sh --reiniciar` | Verificação funcional da disciplina (Parte 1), sem falhas: 40/40. | ~15 s |
| `./testes.sh --com-falhas` | Inclui a seção 7 (Fidelity parado): 41/43, ver a [seção 7](#7-comportamentos-esperados-que-parecem-defeito). | ~1 min |
| `./cenario.sh <falha> [p] [ttl] [compras]` | Script da disciplina: liga uma falha, dispara compras e faz o balanço. | ~40 s |
| [`tests/parte2/testes-propriedades.sh`](../tests/parte2/testes-propriedades.sh) `[P1 … P7 C]` | **Testes das propriedades P1–P7 e das combinações de falhas**: cada teste afirma um critério objetivo e imprime APROVADO/REPROVADO; código de saída ≠ 0 se algum reprovar. Sem argumento, roda tudo. | ~21 min (tudo) |
| `docker compose build imdtravel` | Roda os 124 testes unitários (`src/test`) no build da imagem (ou `mvn test`, com Java 21 e Maven locais). | ~1 min |

Os scripts de medição em [`tests/parte2/scripts/`](../tests/parte2/scripts/) (todos com ajuda na
primeira linha; rodam de qualquer pasta):

| Script | Para quê |
|---|---|
| `rodar-cenario.sh <nome> <args do cenario.sh>` | Roda o `cenario.sh` guardando a saída e os logs filtrados (usado nas evidências). |
| `persistente.sh <falha> [p] [ttl] [compras]` | Falha persistente (P7): chamadas que a dependência recebe, disjuntores e volta ao normal **sem** reiniciar o IMDTravel. `CB_ENABLED=false` mede "sem disjuntor". |
| `pausa.sh <svc> [voo]` | Dependência pausada (`docker compose pause`) com compras contínuas, balanço e bônus por cid. |
| `cenario-combinado.sh` | O `cenario.sh` com uma falha extra (`FALHAS_EXTRA`). |
| `chamadas-por-dependencia.sh <svc> <desde> <ate>` | Requisições recebidas por um serviço num intervalo, por caminho e por minuto. |
| `pontos-por-cid.sh <user>` | Entradas do Fidelity de um usuário, contadas por cid (prova do "exatamente uma vez"). |

## 2. Contrato da compra

`POST /buyTicket` `{ flight, day, user }` continua fazendo `GET /flight` → `GET /convert` →
`POST /sell` → `POST /bonus`, agora dentro de um **prazo total de 4,5 s** contado da chegada da
requisição.

| Resposta | Quando | Corpo |
|---|---|---|
| **`201`** | A venda foi **confirmada** pelo AirlinesHub (`/sell` respondeu 201). | Os campos da Parte 1 (`transactionId`, `flight`, `day`, `user`, `valueUSD`, `valueBRL`, `rate`, `rateAsOf`, `bonus`) + `degraded` + `degradations`. |
| **`200`** | O `/sell` foi enviado e a resposta não veio: **não se sabe** se o assento foi vendido. | Os mesmos campos, com `transactionId: null`, `degraded: true` e `sale-unconfirmed` em `degradations`. |
| `400` / `404` / `409` | Como na Parte 1 (pedido inválido, par desconhecido, esgotado). | `{ error }` |
| **`500`** | A compra não pôde ser feita **e nenhum assento foi vendido** (o `/sell` não foi enviado). | `{ error: "dependency-failure", detail }`, com o motivo legível (ex.: `disjuntor airlineshub-sell aberto: dependência em quarentena por mais 4179 ms`). |

`degraded` é `true` sempre que `degradations` não está vazia.

### Catálogo de degradações

| Código | Quando aparece | O que significa para o cliente |
|---|---|---|
| `flight-cached` | O `/flight` não respondeu a tempo, falhou ou está com o disjuntor aberto, e há preço guardado para o par (voo, dia) com até `FLIGHT_CACHE_MAX_AGE_SEC`. | O preço veio do cache. O preço do catálogo é determinístico, então é o mesmo valor. |
| `rate-cached` | O `/convert` falhou, mandou taxa inválida (fora de [5,0 ; 6,0] ou não numérica) mesmo depois da nova tentativa, ou está com o disjuntor aberto, e há um último valor bom com até `RATE_MAX_AGE_SEC`. | `rate` e `rateAsOf` são o último valor bom (o `rateAsOf` mostra a idade). |
| `sale-unconfirmed` | O `/sell` foi enviado e a resposta não veio (timeout, conexão fechada). **Só com 200.** | A venda pode ou não ter acontecido. O `/sell` **não é repetido**, e nenhum bônus é creditado. Fica em `/sales` como `unconfirmed`. |
| `bonus-pending` | A venda foi confirmada, mas o `/bonus` falhou, não respondeu ou está com o disjuntor aberto. | O bônus **vai ser creditado**, exatamente uma vez, quando o Fidelity voltar (outbox). |

As degradações se combinam, na ordem em que aconteceram. Exemplos medidos nas combinações de falhas:
`["flight-cached","rate-cached"]` (Tempo + Resposta), `["flight-cached","rate-cached","bonus-pending"]`
(Tempo + Resposta + Crash); e, no teste unitário, `["rate-cached","sale-unconfirmed"]` (200 com a taxa do cache).
`sale-unconfirmed` e `bonus-pending` nunca aparecem juntos: sem venda confirmada não há bônus.

### Outros endpoints

- `GET /sales`: cada linha ganhou `status` (`confirmed` ou `unconfirmed`) e `degradations`. A venda
  confirmada é gravada **antes** do `/bonus`; a não confirmada é gravada com `transactionId: null`.
  Linhas da Parte 1 não têm `status`.
- `GET /health`: `{ status, uptimeS, bonusPendentes, disjuntores }`, com o número de bônus no outbox e
  o estado de cada disjuntor (`fechado`, `aberto`, `meio-aberto` ou `desligado`).
- `GET /status` (novo): o estado dos mecanismos de tolerância, só leitura e sempre `200` (quem diz se
  o IMDTravel está vivo é o `/health`):
  ```
  { "uptimeS": 42,
    "disjuntores": { "airlineshub-flight": {"estado":"fechado"}, …, "fidelity": {"estado":"aberto","testeEmMs":28039} },
    "bonus": { "pendentes": 4 },
    "taxa":  { "rate": 5.5, "asOf": "…", "idadeSec": 3, "utilizavel": true, "idadeMaxSec": 60 },
    "voos":  { "paresEmCache": 1, "idadeMaxSec": 3600 } }
  ```
  `testeEmMs` é quanto falta para a chamada de teste de um disjuntor aberto; `taxa.utilizavel` diz se
  o último valor bom ainda pode ser usado numa compra (`idadeSec ≤ RATE_MAX_AGE_SEC`).

Eventos de log novos: `chamada.timeout`, `voo.cache_usado`, `voo.preenchido`, `taxa.rejeitada`,
`taxa.cache_usada`, `venda.nao_confirmada`, `bonus.pendente`, `bonus.entregue` (`origem`
`reconciliado` ou `reenviado`), `disjuntor.aberto` / `meio_aberto` / `fechado` /
`chamada_recusada`.

## 3. Estratégias

Todas as chamadas de saída passam por um **ponto único**, o `Chamadas`
([`client/Chamadas.java`](../src/main/java/br/ufrn/imd/imdtravel/client/Chamadas.java)), que aplica o
prazo, o timeout e o disjuntor, e classifica toda falha em um de três tipos
([`TipoFalha`](../src/main/java/br/ufrn/imd/imdtravel/client/TipoFalha.java)):

- `NAO_ENVIADA`: a requisição certamente não chegou (conexão recusada, sem prazo para começar,
  disjuntor aberto);
- `ENVIADA_SEM_RESPOSTA`: pode ter chegado (timeout de leitura, conexão fechada no meio);
- `RESPOSTA_COM_ERRO`: chegou e voltou com erro (5xx, corpo ilegível).

É essa distinção que decide o que é seguro fazer em seguida.

### Por falha

| Falha | O que acontece com a compra |
|---|---|
| **Tempo** (`/flight` lento) | Timeout de 800 ms → preço do cache (`flight-cached`). Sem cache para o par: 500 rápido, sem vender, e um **preenchimento só de leitura** em segundo plano espera a resposta atrasada (até 15 s) para guardar o preço. Depois de 3 falhas, o disjuntor `airlineshub-flight` abre e as compras usam o cache **sem esperar**. |
| **Omissão** (`/sell` sem resposta) | Timeout de 2,5 s → **200 `sale-unconfirmed`**: a venda pode ter acontecido, então não é 201 nem 500. O `/sell` **nunca é repetido** (repetir pode vender dois assentos) e o bônus não é creditado. Depois de 3 omissões, o disjuntor `airlineshub-sell` abre: as compras recebem **500 em cerca de 20 ms sem vender** até a chamada de teste. |
| **Resposta** (`/convert` errado) | A taxa só é aceita se for número JSON em [5,0 ; 6,0]. Inválida → 1 nova tentativa (com `ttl 0`, cada chamada é sorteada de novo) → senão, o último valor bom (`rate-cached`). Um refresh em segundo plano (a cada 5 s) mantém o último valor bom atualizado; uma taxa ruim nunca o sobrescreve. Taxa rejeitada conta como falha para o disjuntor `exchange`. |
| **Crash** (Fidelity cai no `/bonus`) | A venda já está gravada. A falha do `/bonus` vira `bonus-pending` (201) e o bônus vai para o **outbox**, que o entrega quando o Fidelity volta. Com o disjuntor `fidelity` aberto, a compra nem tenta o `/bonus`. |
| **Dependência pausada** | Equivale a Tempo/Omissão sem fim: os timeouts e o prazo mantêm toda resposta abaixo de 5 s (máximo medido: 3,3 s). AirlinesHub pausado: preço do cache e `/sell` sem resposta (200), depois 500 rápido com o disjuntor aberto. Exchange: `rate-cached`. Fidelity: `bonus-pending`. |

### Por propriedade

- **P1 — prazo total.** Prazo interno de **4,5 s** (500 ms de folga para fila, serialização e rede).
  Cada chamada usa `min(timeout próprio, restante do prazo − 100 ms)` e só começa se houver ao
  menos o timeout de conexão (300 ms); o `/sell` só começa com 1,5 s de orçamento, para nunca ser
  cortado no meio de uma venda legítima. Sem orçamento: 500 rápido, **sem vender**.
- **P2 — nenhum valor inválido.** Validação da taxa antes de qualquer cálculo ou gravação
  (`ValidadorTaxa`): só número JSON finito em [5,0 ; 6,0]. `"abc"`, `"NaN"`, `""`, `"5,50"`, `0`,
  negativos e ×10ᵏ são rejeitados. O valor derivado (`valueBRL`) só é calculado com taxa validada.
- **P3 — no máximo um assento.** O `/sell` é o único passo irreversível e **nunca é repetido**,
  em nenhum caminho (nem pelo worker, nem pelo disjuntor). Na dúvida, a resposta é 200.
- **P4 — resposta honesta.** 201 só com o `/sell` confirmado; 200 quando o `/sell` foi enviado e
  não respondeu; 500 só quando o `/sell` não foi enviado. Toda degradação é declarada na resposta e
  em `/sales`. A venda confirmada é gravada **antes** do `/bonus`, para que uma falha do Fidelity
  não deixe um assento vendido sem registro.
- **P5 — Fidelity não essencial, bônus exatamente uma vez.** Toda falha do `/bonus` vai para um
  **outbox persistente** (`/data/bonus-pendentes.json`), entregue por um **único worker**. Antes de
  reenviar, o worker **reconcilia pelo cid**: consulta `GET /points` e, se o cid já está lá, marca
  como entregue sem POST. Se o POST anterior pode estar em voo (`ENVIADA_SEM_RESPOSTA`), só reenvia
  depois de **duas consultas sem o cid, separadas por `BONUS_SETTLE_MS`** (assentamento). O cid
  do reenvio é o da compra original. `sale-unconfirmed` não gera bônus.
- **P6 — compra possível sob Tempo e Resposta.** Último preço bom por (voo, dia) e última taxa boa,
  ambos **persistidos** em `/data` (gravação atômica) e usados só dentro da idade máxima
  (`FLIGHT_CACHE_MAX_AGE_SEC`, `RATE_MAX_AGE_SEC`). A idade usada aparece no log
  (`voo.cache_usado`/`taxa.cache_usada`, campo `idadeSec`). O preenchimento do cache do voo é só
  leitura (`GET /flight`), nunca uma venda.
- **P7 — falha rápida e volta sozinha.** Um **disjuntor por dependência** (Resilience4j, no ponto
  único `Chamadas`): `airlineshub-flight`, `airlineshub-sell` (separados: o `/flight` lento não
  deve bloquear vendas), `exchange` e `fidelity`. Abre com 50% de falha numa janela de 4 chamadas
  (mínimo 3). Aberto, recusa na hora (`NAO_ENVIADA`) e os caminhos alternativos acima assumem.
  Depois de 10 s, **uma** chamada de teste: sucesso fecha, falha reabre. Contam como falha:
  sem resposta, não enviada, erro de resposta e taxa rejeitada; **não** contam 404/409 nem a chamada
  não iniciada por falta de prazo. O refresh da taxa, o preenchimento do voo e o worker do bônus
  também respeitam o disjuntor. O `fidelity` fica **30 s** aberto: sob Crash com `p=1`, cada
  chamada de teste com `/bonus` derruba o Fidelity por 10 s, e com 10 s o teste cairia bem no
  retorno.

## 4. Parâmetros

Todos ficam no [`docker-compose.yml`](../docker-compose.yml) (serviço `imdtravel`), com o padrão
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

## 5. Rastreabilidade

Os padrões são os do catálogo de *Patterns for Fault Tolerant Software* (Hanmer, 2007). Os testes
`Px.*` são os do [`testes-propriedades.sh`](../tests/parte2/testes-propriedades.sh); os unitários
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

## 6. Resultados

Medido com as mesmas imagens das dependências e os mesmos cenários e parâmetros da BASELINE. Os
números completos estão em [`tests/parte2-fault-tolerant/RESUMO.md`](../tests/parte2-fault-tolerant/RESUMO.md),
e a BASELINE em [`tests/parte2-baseline/RESUMO.md`](../tests/parte2-baseline/RESUMO.md).

| Cenário (`cenario.sh`) | BASELINE | FAULT-TOLERANT |
|---|---|---|
| normal | 5×201, máx. 1,11 s | 5×201, máx. 0,98 s |
| tempo 1 8 | 5×201, **máx. 9,05 s** (P1) | 5×201 `flight-cached`, máx. 1,64 s |
| omissão | **5×500 com 5 assentos vendidos e 0 vendas registradas**, máx. 5,23 s (P1, P4) | 5×200 `sale-unconfirmed`, máx. 2,62 s; 5 vendas `unconfirmed` |
| resposta, 20 compras | 17×201 com **taxa inválida gravada** (17/17) e 3×500, 18 assentos para 17 vendas (P2, P4) | 20×201 `rate-cached`, 0 taxas fora |
| crash | **5×500 com 5 assentos vendidos, 0 vendas e 0 bônus** (P4, P5) | 5×201 `bonus-pending`; 5 bônus, 1 por cid, depois de desligar a falha |
| AirlinesHub / Exchange / Fidelity pausado | **sem resposta em 60 s** (P1) | 3×200 `sale-unconfirmed` (3,34 s) / 3×201 `rate-cached` (1,41 s) / 3×201 `bonus-pending` (0,97 s) |
| propriedades violadas | P1, P2, P4, P5, P6, P7 | **nenhuma** |

**[`testes-propriedades.sh`](../tests/parte2/testes-propriedades.sh): 49 de 49 aprovados** (20 min 37 s;
saída em [`tests/parte2-fault-tolerant/propriedades/`](../tests/parte2-fault-tolerant/propriedades/testes-propriedades.txt)).
Maior resposta sob qualquer falha: 3,38 s (AirlinesHub pausado). Taxas fora da faixa: 0 em 64 respostas
e 64 vendas. No máximo um `/sell` por compra. Bônus: 0 duplicatas em todas as situações, inclusive com
o IMDTravel reiniciado com pendências. Com falha persistente, o disjuntor reduziu as chamadas à
dependência (`/flight` 17,3 → 5,5 por minuto, `/sell` 18,0 → 6,8, `/convert` 47,1 → 7,2, crashes do
Fidelity 6,2 → 2,2), e as compras voltaram ao normal, sem reiniciar o IMDTravel, entre 0,5 e 3,5 s
depois de a dependência voltar.

**A BASELINE continua funcionando:** a tag sobe num worktree separado e passa no `testes.sh`
([`baseline-ainda-funciona/`](../tests/parte2-fault-tolerant/baseline-ainda-funciona/)).

## 7. Comportamentos esperados que parecem defeito

- **`./testes.sh --com-falhas` dá 41/43.** A seção 7 para o Fidelity e afirma o comportamento da
  Parte 1: "a compra devolveu 500" (agora é **201** com `bonus-pending`, em cerca de 0,9 s, em vez de
  500 depois de 73 s) e "nenhuma linha nova em `/sales`" (agora há **+1**, porque a venda confirmada
  é gravada antes do `/bonus`). As duas "falhas" são exatamente o que P4 e P5 pedem. O bônus dessa
  compra é entregue depois que o Fidelity volta. O `testes.sh` não foi alterado.
- **`./cenario.sh crash` (p=1) mostra "bônus creditados 0 ⚠".** Com `p=1`, todo `POST /bonus`
  derruba o Fidelity de novo, então nenhum bônus pode ser entregue enquanto a falha está ligada, e
  o script conta os pontos com ela ligada. Os bônus estão no outbox (`/health`: `bonusPendentes`) e
  são entregues, um por cid, assim que a falha é desligada (ver P5 nos resultados).
- **`./cenario.sh omissao` mostra "⚠ 5 assento(s) vendido(s) sem bônus creditado".** O AirlinesHub
  processou os `/sell` e omitiu as respostas. O IMDTravel não tinha como saber, então respondeu 200
  `sale-unconfirmed`, gravou as vendas como `unconfirmed` e, por decisão de projeto, não creditou bônus
  para uma venda não confirmada.
- **Omissão que vira 500 rápido.** No `cenario.sh omissao` com mais de 5 compras, depois do 3º `/sell`
  sem resposta o disjuntor `airlineshub-sell` abre e as compras seguintes recebem **500 em cerca de
  20 ms, sem vender** (`detail`: `disjuntor airlineshub-sell aberto…`), até a chamada de teste. Não é
  regressão: o IMDTravel para de vender às cegas para um `/sell` que não responde.
- **Disjuntor do `exchange` aberto no começo de um cenário.** O `cenario.sh` recria as três
  dependências antes de reiniciar o IMDTravel. Nesse intervalo, o refresh da taxa falha 3 vezes e o
  disjuntor `exchange` abre (aparece no log), mesmo no cenário `normal`. O reinício logo em seguida
  zera os disjuntores; as compras não são afetadas.

## 8. Limitações conhecidas

- **Cache frio sob Tempo.** Sem preço guardado para o par (voo, dia), a compra sob Tempo dá 500 até o
  primeiro preenchimento em segundo plano (que espera a resposta atrasada, até 15 s).
- **Volta ao normal em até `CB_OPEN_MS`.** Se a chamada de teste falhou pouco antes de a dependência
  voltar, as compras ficam degradadas (ou com 500 rápido, no `/sell`) por até 10 s (30 s no Fidelity).
- **Entrega de bônus mais lenta com o Fidelity intermitente.** Com `crash 0.5`, o disjuntor `fidelity`
  passa 30 s aberto a cada falha: os bônus chegam, mas mais devagar enquanto a falha continua ligada.
- **Bônus perdido se o próprio IMDTravel morrer** entre a gravação da venda e o registro no outbox
  (a falha do POST em linha). Está fora do modelo de falhas, que só derruba as dependências.
- **Pontos do Fidelity apagados quando o container é recriado.** O Fidelity guarda os pontos em
  memória; recriar o container (como o `cenario.sh` faz para desligar a falha) apaga entradas já
  entregues. É um comportamento do serviço externo.
- **A chamada de teste do disjuntor do `/sell` é uma compra real.** Com o disjuntor meio-aberto, a
  compra que passa vende de fato; se a Omissão continuar, ela vira mais um 200 `sale-unconfirmed`.

O histórico de desenvolvimento (medições de cada etapa, IMD03 a IMD06) fica em
[`tests/parte2-dev/`](../tests/parte2-dev/).
