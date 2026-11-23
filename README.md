# IMDTravel — Parte 1 (BASELINE)

Projeto da disciplina de Tolerância a Falhas (DIMAp/UFRN). Implementação própria do
**IMDTravel**, o orquestrador de compra de passagens. AirlinesHub, Exchange e Fidelity
são serviços externos ("caixas-pretas"), usados a partir das imagens publicadas no Docker Hub.

Esta versão **não tem nenhum mecanismo de tolerância a falhas**, por requisito: nenhum
timeout configurado, nenhuma repetição, nenhum caminho alternativo, cache ou valor padrão.
Falha de dependência vira 500.

## Equipe

- Victor Morais ([@renyiblack](https://github.com/renyiblack))
- Arthur Vinicius ([@arthurvgcs](https://github.com/arthurvgcs))

## Linguagem e framework

- **Java 21** com **Spring Boot 3.4** (Spring MVC, Tomcat embutido).
- Chamadas de saída com o **`RestClient`** do Spring, criado com `RestClient.builder()` sem
  nenhuma configuração de timeout, ou seja, o padrão da biblioteca. Com o JDK 21 no classpath, o
  `RestClient` usa o `java.net.http.HttpClient`, que não tem timeout de leitura por padrão.
- Build com Maven dentro do container (`Dockerfile` multi-stage): não é preciso ter Java
  instalado na máquina.

## Como executar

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

## O que o IMDTravel faz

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

## Instrumentação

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

## Catálogo de voos usado

O padrão do AirlinesHub: 3 voos × 7 dias (2026-12-01 a 2026-12-07), 20 assentos por par.

| Voo | Preço em 2026-12-01 | Acréscimo por dia | Preço em 2026-12-07 |
|---|---|---|---|
| IMD100 | US$ 350,50 | US$ 12,25 | US$ 424,00 |
| IMD200 | US$ 420,50 | US$ 12,25 | US$ 494,00 |
| IMD300 | US$ 510,50 | US$ 12,25 | US$ 584,00 |

Taxa de câmbio inicial 5,50, variando até ±0,3% a cada 10 s, dentro de 5,00 a 6,00.
Tudo configurável por variáveis de ambiente no [`docker-compose.yml`](docker-compose.yml).

## Testes realizados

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

## Estrutura

| Caminho | Conteúdo |
|---|---|
| `src/main/java/.../compra/` | `CompraService` (as quatro chamadas), pedido, resposta, cálculo |
| `src/main/java/.../client/` | `RestClient` de cada dependência e o interceptor de correlação/log |
| `src/main/java/.../vendas/` | Registro local de vendas (JSON Lines no volume) |
| `src/main/java/.../web/` | Controller, filtro de correlação, tradução de erros |
| `src/main/java/.../log/` | Formatador de log JSON |
| `tests/` | Evidências: saída do `testes.sh` e logs |
