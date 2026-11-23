# Evidências — execução de 2026-11-23

| Arquivo | Conteúdo |
|---|---|
| `testes-sh-com-falhas.txt` | `docker compose ps` e a saída completa de `./testes.sh --com-falhas`: **43 passaram, 0 falharam**. |
| `imdtravel.log` | Log estruturado (JSON por linha) do IMDTravel durante a execução. |
| `fidelity.log` | Log do Fidelity: a parada e a volta durante a seção 7. |

AirlinesHub e Exchange (imagens de referência) não registram linhas por requisição, por isso
não há log deles para este período.

## Fidelity parado (seção 7)

A compra devolveu **500 após 73 s**. Antes da falha o assento já tinha sido consumido (`/sell` → 201),
e nenhuma venda foi registrada em `/sales`. Para ver a sequência:

```
CID=$(jq -r 'select(.event=="compra.falhou") | .cid' imdtravel.log)
jq -c --arg c "$CID" 'select(.cid==$c) | {ts,event,ms,dep,path,status,erro}' imdtravel.log
```

```
requisicao.recebida  /buyTicket
chamada.respondida   airlineshub /flight   200     2 ms
chamada.respondida   exchange    /convert  200     1 ms
chamada.respondida   airlineshub /sell     201   505 ms   ← assento consumido
chamada.falhou       fidelity    /bonus          72892 ms  ConnectException
compra.falhou        ResourceAccessException
resposta.enviada     /buyTicket            500 73404 ms
```

Uma execução anterior, no mesmo ambiente, deu o mesmo resultado, com a falha em 71 s.
