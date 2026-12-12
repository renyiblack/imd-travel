# Parte 3 — roteiro do vídeo (alvo: 19–20 min; aceito: 17–23 min)

Requisitos da especificação (§5): explica o relatório (mecanismos, código e evidências); mostra **pelo
menos uma execução real das duas versões com as falhas ligadas** (não só capturas de tela); **os dois
membros aparecem falando**; link no README, acessível sem pedir permissão (YouTube não listado ou Google
Drive com "qualquer pessoa com o link").

Material: `docs/parte3/relatorio.pdf` (os slides são o roteiro visual) e um terminal na raiz do
repositório, na branch `parte3`. **A = Arthur, V = Victor.**

## Antes de gravar

1. Docker Desktop aberto, nada pesado rodando; `docker compose -p p3 ... down -v` não é preciso (o script faz).
2. Duas abas de terminal: uma para `./evidencias/executar.sh BASELINE`, outra para `FAULT-TOLERANT`
   (as duas usam a porta 8080 e o mesmo nome de projeto: **uma de cada vez**).
3. Uma terceira aba para mostrar o `/status` ao vivo durante a execução da FT:
   `while true; do curl -s localhost:8080/status | jq -c '{disjuntores, bonus}'; sleep 2; done`.
4. Gravar a tela inteira e a voz dos dois. As esperas (subida, assentamento de 120 s) são
   **aceleradas na edição** com o relógio visível; nada é cortado da execução.

## Roteiro

| Min. | Quem | Tela | Fala (pontos) |
|---|---|---|---|
| 0:00–1:00 | A | slide 1 | Equipe, objetivo da Parte 3: explicar cada mecanismo e demonstrar com as quatro falhas ligadas ao mesmo tempo nas duas tags. |
| 1:00–2:30 | V | slide 2 | O caminho da compra, as quatro falhas e o que a BASELINE faz com cada uma; P1–P7 (nota sobre o "P1–P12"). |
| 2:30–4:00 | A | slides 3–4 | A lista dos mecanismos e a visão de conjunto: a ordem em que cada um age numa compra e o que roda em segundo plano. |
| 4:00–5:00 | V | terminal + slide 14 | **Execução ao vivo, parte 1:** mostra `falhas.env`, `compose.falhas.yml` (só imagens e `FAULT_*`) e dispara `./evidencias/executar.sh BASELINE`. As compras começam a sair. |
| 5:00–7:00 | A | slides 5–6 | M1 prazo e timeouts, M2 classificação da falha (código: `Prazo.timeoutPara`, `TipoFalha.classificar`). |
| 7:00–9:00 | V | slides 7–8 | M3 validação, M4 nova tentativa, M5 último valor bom (código + o efeito do disjuntor `exchange`). |
| 9:00–10:30 | A | slide 9 | M6 cache do voo e M7 preenchimento; a limitação do cache frio. |
| 10:30–11:30 | V | terminal | Volta à BASELINE: o balanço do `medir.sh` (acima do prazo, valores inválidos em `/sales`, assentos sem venda, bônus faltando). Dispara `./evidencias/executar.sh FAULT-TOLERANT`. |
| 11:30–13:00 | A | slide 10 | M9 `/sell` nunca repetido e 200 `sale-unconfirmed`; M10 degradação declarada. |
| 13:00–15:00 | V | slide 11 + aba do `/status` | M8 venda antes do bônus, M11 outbox, M12 reconciliação; mostra `bonus.pendentes` subindo e descendo no `/status` ao vivo. |
| 15:00–16:30 | A | slide 12 + `/status` | M13 disjuntores: Resilience4j, configuração, um ciclo abre → recusa → meio-aberto → fecha no log; os disjuntores abertos no `/status`. |
| 16:30–17:30 | V | terminal | O balanço da FT: nenhuma compra acima do prazo, nenhum valor inválido, todo assento com registro, bônus devidos = creditados. |
| 17:30–19:00 | A+V | slides de resultados e ligação | A tabela das 3 execuções (mediana) e cada diferença ligada ao mecanismo que a explica; as evidências por mecanismo. |
| 19:00–20:00 | A+V | slide de avaliação | O que melhorou, o que **não** melhorou (500 rápidos com o disjuntor do `/sell` aberto e por cache frio; menos 201 que a BASELINE) e por quê; encerramento. |

## Depois de gravar

1. Conferir a duração (17–23 min) e que os dois aparecem falando.
2. Subir como **não listado** (YouTube) ou com acesso "qualquer pessoa com o link" (Drive).
3. Abrir o link numa **janela anônima** para confirmar que não pede permissão.
4. Pôr o link em `docs/parte3/link-video.txt` e no README (seção Parte 3), rodar `./docs/parte3/gerar.sh`
   (atualiza a capa do PDF) e commitar.
