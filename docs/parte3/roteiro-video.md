# Parte 3 — roteiro da apresentação (vídeo)

Duração alvo: **20 min** (a especificação aceita de 17 a 23). **A = Arthur, V = Victor.**
Os slides são os de [relatorio.pdf](relatorio.pdf); os números entre parênteses são os da página.

O que a especificação exige do vídeo (§5) e onde isso aparece aqui:

| Exigência | Onde |
|---|---|
| Explica os mecanismos, o código e as evidências | blocos 3 a 12 |
| Execução real das duas versões, com as falhas ligadas | blocos 4, 7 e 11 (terminal) |
| Todos os membros falam e aparecem | os dois se alternam por bloco |
| Link no README, sem pedido de permissão | "Depois de gravar" |

## Antes de gravar

1. Docker aberto, porta 8080 livre, nada pesado rodando. Branch `parte3`, na raiz do repositório.
2. **Ensaiar as duas execuções uma vez.** Isso baixa as imagens e aquece o cache do build; sem isso, a
   subida demora bem mais que os ~20 s previstos.
3. Três abas de terminal, com fonte grande:
   - **aba 1**, BASELINE: `./evidencias/executar.sh BASELINE evidencias/video/baseline`
   - **aba 2**, FAULT-TOLERANT: `./evidencias/executar.sh FAULT-TOLERANT evidencias/video/fault-tolerant`
   - **aba 3**, estado ao vivo:
     `while true; do curl -s localhost:8080/status | jq -c '{cb: (.disjuntores | map_values(.estado)), bonus}'; sleep 2; done`
4. As abas 1 e 2 usam a mesma porta: **uma execução de cada vez**. Cada uma leva cerca de 4,5 min
   (20 s de subida, 80 s de carga, 120 s de assentamento e a coleta).
5. Apagar `evidencias/video/` depois do ensaio, para a gravação começar com a pasta limpa.

A saída da gravação vai para `evidencias/video/`, e não para `evidencias/saidas/`, porque o `gerar.sh` usa
por padrão a pasta mais recente de `saidas/` e trocaria os números do relatório.

## Linha do tempo

| # | Min. | Quem | Tela | Assunto |
|---|---|---|---|---|
| 1 | 0:00–0:45 | A | slide 1 | Abertura |
| 2 | 0:45–2:15 | V | slide 2 | O problema e as quatro falhas |
| 3 | 2:15–3:30 | A | slides 3 e 4 | Os mecanismos e a visão de conjunto |
| 4 | 3:30–4:30 | V | slide 14 e aba 1 | Procedimento; **dispara a BASELINE** |
| 5 | 4:30–6:15 | A | slides 5 e 6 | M1 prazo e timeout, M2 classificação |
| 6 | 6:15–8:00 | V | slides 7 e 8 | M3 validação, M4 nova tentativa, M5 último valor bom |
| 7 | 8:00–9:00 | A | abas 1 e 2 | Balanço da BASELINE; **dispara a FAULT-TOLERANT** |
| 8 | 9:00–10:15 | V | slides 12 e 13, aba 3 | M13 disjuntores, M14 `/status` ao vivo |
| 9 | 10:15–12:00 | A | slide 11, aba 3 | M8, M11 e M12: o bônus exatamente uma vez |
| 10 | 12:00–14:00 | V, A | slides 9 e 10 | M6 e M7 (V); M9 e M10 (A) |
| 11 | 14:00–15:00 | V | aba 2 | Balanço da FAULT-TOLERANT |
| 12 | 15:00–17:45 | A, V | slides 15 a 22 | Resultados oficiais (A); evidências no log (V) |
| 13 | 17:45–18:45 | A | slide 23 | Cada diferença e o mecanismo que a explica |
| 14 | 18:45–20:00 | V, A | slide 24 | Avaliação e encerramento |

Se a execução ainda não tiver terminado no bloco 7 ou 11, siga para o bloco seguinte e volte ao terminal depois.

## Falas

São pontos de apoio, não texto para ler.

### 1. Abertura (A)
- Quem somos e o que é o IMDTravel: uma compra de passagem que depende de três serviços.
- "Temos duas versões, a BASELINE, sem proteção, e a FAULT-TOLERANT. Vamos explicar cada mecanismo e
  provar, rodando as duas com as quatro falhas ligadas, o que mudou."

### 2. O problema (V)
- A ordem da compra: `/flight`, `/convert`, `/sell`, `/bonus`.
- Uma falha por chamada: **Tempo** atrasa o preço, **Resposta** corrompe a taxa, **Omissão** vende e não
  responde, **Crash** derruba o Fidelity.
- A mais traiçoeira é a Omissão: "o assento foi vendido e nós não sabemos".
- As propriedades da Parte 2 são P1 a P7. A especificação da Parte 3 cita P1–P12, mas só sete estão definidas.

### 3. Visão de conjunto (A)
- Mostrar a lista sem ler linha por linha; agrupar:
  **limitar o tempo** (M1, M13), **entender a falha** (M2, M3), **ter um plano B** (M4 a M7),
  **não mentir nem duplicar** (M8 a M12) e **observar** (M14).
- No slide 4, seguir uma compra da esquerda para a direita. O que roda em segundo plano: refresh da taxa,
  preenchimento do preço e worker do bônus.

### 4. Procedimento e disparo da BASELINE (V)
- Mostrar `evidencias/falhas.env`: os mesmos `p` e `ttlSec` nas duas versões.
- 150 compras, uma a cada 500 ms, **sem esperar a anterior**: as compras se sobrepõem.
- O script tira o código da tag com `git archive`: trocar de versão é trocar o argumento.
- Disparar a aba 1 e mostrar as linhas com o commit da tag e as falhas ligadas.

### 5. M1 e M2 (A)
- M1, em `Prazo.timeoutPara`: cada chamada recebe o menor valor entre o próprio timeout e o que resta dos
  4,5 s. Se não couber, nem começa.
- Os 4,5 s deixam 500 ms de folga para o limite de 5 s. O `/sell` tem 2,5 s porque o mais lento
  medido levou 922 ms.
- M2, em `TipoFalha.classificar`: não enviada, enviada sem resposta, resposta com erro. "Essa distinção decide
  o que é seguro fazer depois. Na dúvida, assumimos que o pedido pode ter chegado."

### 6. M3, M4 e M5 (V)
- M3: só aceita número JSON entre 5,0 e 6,0, e o valor em reais só é calculado depois disso.
- M4: uma nova tentativa, se ainda couber o `/sell` no prazo. Repetir o `/convert` é seguro, pois é só leitura.
- M5: o último valor bom, com até 60 s, declarado como `rate-cached`.
- Limitação: uma taxa errada **dentro** da faixa passa.

### 7. Balanço da BASELINE e disparo da FAULT-TOLERANT (A)
- Ler quatro linhas do balanço: acima do prazo, inválidas em `/sales`, assentos sem venda registrada,
  bônus devidos × creditados.
- "Cada assento sem venda registrada é um cliente que viu erro numa passagem que foi vendida."
- Disparar a aba 2: mesmo comando, outra tag.

### 8. M13 e M14, com o `/status` ao vivo (V)
- Resilience4j, janela das 4 últimas chamadas, mínimo de 3: com 50% de falha, abre.
- Aberto por 10 s (30 s no Fidelity), recusa na hora; depois admite uma chamada de teste.
- `/flight` e `/sell` têm disjuntores separados: preço lento não deve impedir a venda.
- Na aba 3, apontar um disjuntor que está `aberto` e voltar a ele quando fechar.

### 9. M8, M11 e M12 (A)
- M8: a venda é gravada **antes** do `/bonus`. Na BASELINE é depois, e por isso o Crash apaga a venda.
- M11: o bônus que falhou vai para um outbox em disco, e um único worker entrega.
- M12: antes de reenviar, consulta `/points` pelo cid. "O Fidelity não tem chave de idempotência, então
  a garantia de exatamente uma vez fica do nosso lado."
- Na aba 3, mostrar `bonus.pendentes` subindo e depois chegando a zero, com o Crash ainda ligado.

### 10. M6 e M7 (V), M9 e M10 (A)
- V: sem `/flight`, usa o preço guardado, seguro porque o preço de um par (voo, dia) não muda. A resposta
  atrasada ainda é aproveitada para encher o cache. Limitação: cache frio dá 500.
- A: `/sell` sem resposta **nunca** é repetido, pois repetir pode vender dois assentos. A resposta é 200
  `sale-unconfirmed`: nem 201, nem 500.
- A: todo plano B usado aparece em `degradations`, na resposta e em `/sales`.

### 11. Balanço da FAULT-TOLERANT (V)
- As mesmas quatro linhas do bloco 7, lado a lado com a aba 1: o esperado é zero acima do prazo, zero inválidas, zero
  assentos sem registro e bônus devidos iguais aos creditados.
- Os totais mudam a cada execução, porque as falhas são sorteadas. O que não muda são os zeros.

### 12. Resultados oficiais e evidências (A nos slides 15 a 18, V nos slides 19 a 22)

Medianas de três execuções de cada versão:

| | BASELINE | FAULT-TOLERANT |
|---|---:|---:|
| Acima de 5 s | 29 | 0 |
| Tempo p95 | 6,85 s | 2,52 s |
| Vendas com valor inválido | 18 | 0 |
| Assentos sem venda registrada | 67 | 0 |
| Bônus não creditados | 37 | 0 |
| 201 com valor válido | 53 | 64 |

- A: no gráfico do slide 17, comparar as duas versões com a linha do prazo.
- V: não ler todos os logs. Escolher **dois** e seguir o `X-Correlation-Id`: a compra 8 (Omissão → um só
  `/sell` → 200, slide 21) e a compra 82 (Crash → outbox → entregue, slides 21 e 22).

### 13. A ligação (A)
- Prazo ← M1, M13 e M6. Valor válido ← M3, M4 e M5. Assento registrado ← M2, M8 e M9. Bônus ← M8, M11 e M12.
- As duas versões têm 500, mas o da BASELINE pode esconder uma venda; o da FAULT-TOLERANT garante que nada
  foi vendido.

### 14. Avaliação e encerramento (V começa, A fecha)
- V: "Nem tudo melhorou." Em duas das três execuções concluímos **menos** 201 que a BASELINE. O disjuntor do
  `/sell` fica 10 s aberto, mas a janela de Omissão dura só 4 s.
- V: uma quarentena menor, ou crescente, recuperaria parte dessas compras.
- A: a quantidade de 201 varia muito e três execuções não bastam para compará-la. As violações, sim: zero em
  todas as execuções da FAULT-TOLERANT, e muitas em todas as da BASELINE.
- A: fechar com "o sistema não passou a vender sempre; passou a responder no prazo e a nunca mentir sobre a venda".

## Perguntas prováveis

| Pergunta | Resposta curta |
|---|---|
| Por que não repetir o `/sell`? | Não há chave de idempotência: repetir pode consumir dois assentos (P3). |
| Por que 200, e não 202 ou 500? | A especificação da Parte 2 pede 200 quando não se sabe se a venda aconteceu. |
| Quem recebe 200 ganha bônus? | Não. Sem venda confirmada não há bônus devido; a venda fica como `unconfirmed`. |
| E se o IMDTravel cair no meio? | Vendas, taxa, cache e outbox ficam em disco. Entre gravar a venda e registrar a pendência, o bônus se perde; é uma limitação declarada. |
| Por que a BASELINE sofreu mais falhas? | Ela chama as dependências em toda compra; a FAULT-TOLERANT chama menos, por causa dos disjuntores. |
| Os 500 da FAULT-TOLERANT são falha? | São recusas rápidas e sem venda. É o custo do disjuntor, discutido na avaliação. |

## Depois de gravar

1. Conferir a duração (17 a 23 min) e se os dois aparecem falando.
2. Publicar como **não listado** no YouTube, ou no Drive com acesso "qualquer pessoa com o link".
3. Abrir o link numa **janela anônima**.
4. Pôr o link em `docs/parte3/link-video.txt` e no README (seção da Parte 3) e atualizar a capa do PDF com
   `./docs/parte3/gerar.sh evidencias/saidas/2026-12-12`.
5. Commitar também `evidencias/video/`: são as saídas da execução mostrada no vídeo.
