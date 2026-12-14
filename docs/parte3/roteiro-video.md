# Parte 3 — roteiro do vídeo

Cada um grava a sua parte **sozinho**, e depois os dois vídeos são unidos.

| Vídeo | Quem | Slides | Assunto | Duração |
|---|---|---|---|---|
| 1 | **Arthur** | 1 a 13 | Explicar: o problema e todos os mecanismos (M1 a M14) | 11:30 |
| 2 | **Victor** | 14 a 24 | Demonstrar: execução real, resultados e avaliação | 9:00 |
| | | | **Total** | **20:30** |

A especificação (§5) aceita de 17 a 23 min. Cada um pode variar até 1 min sem sair da faixa.
Os slides são os de [relatorio.pdf](relatorio.pdf), na ordem, sem voltar. As falas são pontos de apoio, não texto para ler.

## Combinar antes de gravar

- **O mesmo PDF**, o da branch `parte3` no GitHub.
- Vídeo em **1920×1080, 30 fps**, slides ou terminal em tela cheia, com a **voz** de cada um narrando a sua parte.
- Cada um **diz o próprio nome** no início, para ficar claro quem está falando.
- Microfone próximo e 2 s de silêncio no começo e no fim, para facilitar o corte.
- As duas versões rodam **na mesma máquina**, a do Victor. O Arthur não precisa de Docker.

---

# Vídeo 1 — Arthur (11:30)

| Min. | Slide | Assunto |
|---|---|---|
| 0:00–0:30 | 1 | Abertura |
| 0:30–1:45 | 2 | O problema e as quatro falhas |
| 1:45–3:00 | 3 e 4 | Os mecanismos e o caminho da compra |
| 3:00–4:30 | 5 e 6 | M1 prazo e timeout, M2 classificação da falha |
| 4:30–6:15 | 7 e 8 | M3 validação, M4 nova tentativa, M5 último valor bom |
| 6:15–7:15 | 9 | M6 cache do voo, M7 preenchimento |
| 7:15–8:30 | 10 | M9 `/sell` nunca repetido, M10 degradação declarada |
| 8:30–9:45 | 11 | M8 venda antes do bônus, M11 outbox, M12 reconciliação |
| 9:45–11:00 | 12 | M13 circuit breaker |
| 11:00–11:30 | 13 | M14 `/status`; passagem |

### Abertura (slide 1)
- "Eu sou o Arthur, e este trabalho é meu e do Victor. O IMDTravel vende passagens e depende de três serviços."
- "Eu explico o problema e os mecanismos. Depois o Victor roda as duas versões, com e sem tolerância, com todas as
  falhas ligadas, e mostra os resultados."

### O problema (slide 2)
- A ordem da compra: `/flight`, `/convert`, `/sell`, `/bonus`.
- Uma falha por chamada: **Tempo** atrasa o preço, **Resposta** corrompe a taxa, **Omissão** vende e não responde,
  **Crash** derruba o Fidelity.
- A mais traiçoeira é a Omissão: "o assento foi vendido e nós não sabemos".
- As propriedades da Parte 2 são P1 a P7. A especificação da Parte 3 cita P1–P12, mas só sete estão definidas.

### Os mecanismos e o caminho da compra (slides 3 e 4)
- Não ler a tabela; agrupar: **limitar o tempo** (M1, M13), **entender a falha** (M2, M3), **ter um plano B**
  (M4 a M7), **não mentir nem duplicar** (M8 a M12) e **observar** (M14).
- No slide 4, seguir uma compra da esquerda para a direita.
- Em segundo plano: refresh da taxa, preenchimento do preço e worker do bônus.

### M1 e M2 (slides 5 e 6)
- M1, em `Prazo.timeoutPara`: cada chamada recebe o menor valor entre o próprio timeout e o que resta dos 4,5 s.
  Se não couber, nem começa.
- Os 4,5 s deixam 500 ms de folga para o limite de 5 s. O `/sell` tem 2,5 s porque o mais lento medido levou 922 ms.
- M2, em `TipoFalha.classificar`: não enviada, enviada sem resposta, resposta com erro. "Essa distinção decide o que é
  seguro fazer depois. Na dúvida, assumimos que o pedido pode ter chegado."

### M3, M4 e M5 (slides 7 e 8)
- M3: só aceita número JSON entre 5,0 e 6,0, e o valor em reais só é calculado depois disso.
- M4: uma nova tentativa, se ainda couber o `/sell` no prazo. Repetir o `/convert` é seguro, pois é só leitura.
- M5: o último valor bom, com até 60 s, declarado como `rate-cached`.
- Limitação: uma taxa errada **dentro** da faixa passa.

### M6 e M7 (slide 9)
- M6: sem `/flight`, usa o preço guardado. É seguro porque o preço de um par (voo, dia) não muda.
- M7: a resposta atrasada ainda é aproveitada para encher o cache.
- Limitação: com o cache vazio, a compra dá 500, sem vender.

### M9 e M10 (slide 10)
- `/sell` sem resposta **nunca** é repetido, pois repetir pode vender dois assentos.
- A resposta é 200 `sale-unconfirmed`: nem 201, porque não sabemos se vendeu, nem 500, porque pode ter vendido.
- Todo plano B usado aparece em `degradations`, na resposta e em `/sales`.

### M8, M11 e M12 (slide 11)
- M8: a venda é gravada **antes** do `/bonus`. Na BASELINE é depois, e por isso o Crash apaga a venda.
- M11: o bônus que falhou vai para um outbox em disco, e um único worker entrega.
- M12: antes de reenviar, consulta `/points` pelo cid. "O Fidelity não tem chave de idempotência, então a garantia de
  exatamente uma vez fica do nosso lado."

### M13 (slide 12)
- "Falta o mecanismo que decide quando parar de insistir: o circuit breaker, que no slide aparece como disjuntor." Foi
  feito com o Resilience4j.
- Com metade das últimas 4 chamadas falhando (mínimo de 3 chamadas), ele abre e passa a recusar na hora, sem chamar o
  serviço.
- Fica aberto por 10 s (30 s no Fidelity) e depois deixa passar uma chamada de teste: se der certo, fecha.
- `/flight` e `/sell` têm circuit breakers separados: preço lento não deve impedir a venda.

### M14 (slide 13)
- O `/status` mostra o estado de cada circuit breaker e quantos bônus estão pendentes.

**Passagem:** "Esses são os mecanismos. Agora o Victor mostra tudo isso funcionando."

---

# Vídeo 2 — Victor (9:00)

| Min. | Tela | Assunto |
|---|---|---|
| 0:00–1:00 | slide 14 | Apresentação e procedimento |
| 1:00–2:30 | terminal | **Execução da BASELINE** |
| 2:30–4:30 | terminal | **Execução da FAULT-TOLERANT**, com o `/status` ao vivo |
| 4:30–5:45 | slides 15 a 18 | Resultados oficiais |
| 5:45–7:00 | slides 19 a 22 | Os mecanismos nos logs |
| 7:00–7:45 | slide 23 | Cada diferença e o mecanismo que a explica |
| 7:45–9:00 | slide 24 | Avaliação e encerramento |

## Gravar as execuções primeiro

Cada execução leva cerca de 4 min. Grave a tela das duas **antes**, inteiras, e narre por cima na edição.

1. Docker aberto, portas 8080 e 8081 livres, na raiz do repositório, branch `parte3`. Deixar um relógio visível na tela.
2. Rodar as duas uma vez como ensaio, para baixar as imagens, e apagar `evidencias/video/`.
3. Gravar, **uma execução de cada vez**:
   - `./evidencias/executar.sh BASELINE evidencias/video/baseline`
   - `./evidencias/executar.sh FAULT-TOLERANT evidencias/video/fault-tolerant`
4. Durante a segunda, deixar ao lado outro terminal com:
   `while true; do curl -s localhost:8081/status | jq -c '{cb: (.disjuntores | map_values(.estado)), bonus}'; sleep 2; done`
5. Na edição, **acelerar** as esperas e avisar na tela ("acelerado 8×"). Não cortar: a especificação pede uma
   execução real. Deixar em velocidade normal o comando, o começo das compras e o balanço final.

A saída vai para `evidencias/video/`, e não para `evidencias/saidas/`, porque o `gerar.sh` usa por padrão a pasta mais
recente de `saidas/` e trocaria os números do relatório.

## Falas

### Procedimento (slide 14)
- "Eu sou o Victor. O Arthur explicou os mecanismos; agora vamos ver as duas versões rodando com as mesmas falhas."
- O mesmo script para as duas versões: trocar de versão é trocar o argumento, porque ele tira o código da tag.
- 150 compras, uma a cada 500 ms, **sem esperar a anterior**: as compras se sobrepõem.
- As quatro falhas ligadas ao mesmo tempo, com os mesmos valores nas duas, e estado limpo antes de cada uma.

### Execução da BASELINE (terminal)
- Mostrar o comando e a linha com as falhas ligadas.
- No balanço, ler quatro linhas: acima do prazo, inválidas em `/sales`, assentos sem venda registrada, bônus devidos ×
  creditados.
- "Cada assento sem venda registrada é um cliente que viu erro numa passagem que foi vendida."

### Execução da FAULT-TOLERANT (terminal e `/status`)
- "Mesmo comando, outra tag."
- No `/status`, apontar um circuit breaker `aberto` e depois `fechado`, sem ninguém intervir: é o M13 que o Arthur
  explicou.
- Mostrar `bonus.pendentes` subindo e chegando a zero, com o Crash ainda ligado: é o outbox (M11).
- Ler as mesmas quatro linhas do balanço. O esperado é zero acima do prazo, zero inválidas, zero assentos sem registro e
  bônus devidos iguais aos creditados.
- Os totais mudam a cada execução, porque as falhas são sorteadas. O que não muda são os zeros.

### Resultados oficiais (slides 15 a 18)
Medianas de três execuções de cada versão:

| | BASELINE | FAULT-TOLERANT |
|---|---:|---:|
| Acima de 5 s | 29 | 0 |
| Tempo p95 | 6,85 s | 2,52 s |
| Vendas com valor inválido | 18 | 0 |
| Assentos sem venda registrada | 67 | 0 |
| Bônus não creditados | 37 | 0 |
| 201 com valor válido | 53 | 64 |

- No gráfico do slide 17, comparar as duas versões com a linha do prazo.

### Os mecanismos nos logs (slides 19 a 22)
- Não ler tudo. Escolher **duas** compras e seguir o `X-Correlation-Id`:
  - a **8**, no slide 21: Omissão → um só `/sell` → 200;
  - a **82**, nos slides 21 e 22: Crash → outbox → bônus entregue.

### A ligação (slide 23)
- Prazo: M1, M6 e M13. Valor válido: M3, M4 e M5. Assento registrado: M2, M8 e M9. Bônus: M8, M11 e M12.
- As duas versões têm 500, mas o da BASELINE pode esconder uma venda; o da FAULT-TOLERANT garante que nada foi vendido.

### Avaliação e encerramento (slide 24)
- "Nem tudo melhorou." Em duas das três execuções concluímos **menos** 201 que a BASELINE: o circuit breaker do `/sell`
  fica 10 s aberto, mas a janela de Omissão dura só 4 s. Um tempo menor, ou crescente, recuperaria parte das compras.
- A quantidade de 201 varia muito, e três execuções não bastam para compará-la. As violações, sim: zero em todas as
  execuções da FAULT-TOLERANT, e muitas em todas as da BASELINE.
- Fechar: "o sistema não passou a vender sempre; passou a responder no prazo e a nunca mentir sobre a venda."

---

# Unir os vídeos

Em qualquer editor: vídeo 1, depois vídeo 2, com o volume parecido. Ou com o `ffmpeg`, que também iguala o tamanho, os
quadros por segundo e o volume:

```bash
ffmpeg -i arthur.mp4 -i victor.mp4 -filter_complex "
[0:v]scale=1920:1080:force_original_aspect_ratio=decrease,pad=1920:1080:-1:-1,setsar=1,fps=30,format=yuv420p[v0];
[1:v]scale=1920:1080:force_original_aspect_ratio=decrease,pad=1920:1080:-1:-1,setsar=1,fps=30,format=yuv420p[v1];
[0:a]loudnorm,aresample=48000,aformat=channel_layouts=stereo[a0];
[1:a]loudnorm,aresample=48000,aformat=channel_layouts=stereo[a1];
[v0][a0][v1][a1]concat=n=2:v=1:a=1[v][a]" \
  -map "[v]" -map "[a]" -c:v libx264 -crf 20 -c:a aac -movflags +faststart parte3.mp4
```

Os arquivos de vídeo não vão para o repositório, só o link.

# Depois de unir

1. Conferir a duração (17 a 23 min), o volume na passagem e se os dois se identificam e falam.
2. Publicar como **não listado** no YouTube, ou no Drive com acesso "qualquer pessoa com o link".
3. Abrir o link numa **janela anônima**.
4. Pôr o link em `docs/parte3/link-video.txt` e no README (seção da Parte 3) e atualizar a capa do PDF com
   `./docs/parte3/gerar.sh evidencias/saidas/2026-12-12`.
5. Commitar também `evidencias/video/`: são as saídas da execução mostrada no vídeo.

# Perguntas prováveis (para os dois)

| Pergunta | Resposta curta |
|---|---|
| Por que não repetir o `/sell`? | Não há chave de idempotência: repetir pode consumir dois assentos (P3). |
| Por que 200, e não 202 ou 500? | A especificação da Parte 2 pede 200 quando não se sabe se a venda aconteceu. |
| Quem recebe 200 ganha bônus? | Não. Sem venda confirmada não há bônus devido; a venda fica como `unconfirmed`. |
| E se o IMDTravel cair no meio? | Vendas, taxa, cache e outbox ficam em disco. Entre gravar a venda e registrar a pendência, o bônus se perde; é uma limitação declarada. |
| Por que a BASELINE sofreu mais falhas? | Ela chama as dependências em toda compra; a FAULT-TOLERANT chama menos, por causa dos circuit breakers. |
| Os 500 da FAULT-TOLERANT são falha? | São recusas rápidas e sem venda. É o custo do circuit breaker, discutido na avaliação. |
