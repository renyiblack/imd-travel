# IMD07 — rodadas de desenvolvimento do testes-propriedades.sh

- `propriedades-rodada-1/`: primeira rodada completa (gravada em `tests/parte2-fault-tolerant/propriedades/`, como diz
  o cabeçalho, e movida para cá). Ficou 45 de 49 por **dois defeitos do próprio script de
  teste**, corrigidos antes da rodada final (`tests/parte2-fault-tolerant/propriedades/`):
  1. Nas combinações, os logs eram coletados depois de recriar as dependências para desligar as falhas.
     Recriar um container apaga os logs dele, por isso apareceram "0 /sell recebidos" e "corrupções
     injetadas: 0", e P2/P4 de `c-tempo-resposta` e `c-tempo-resposta-crash` reprovaram. O IMDTravel estava
     certo: 12 assentos para 12 vendas confirmadas, taxas válidas, 1 bônus por cid. O P3 de
     `c-omissao-crash` passou sem dados pelo mesmo motivo. Correção: os logs são guardados antes de cada
     recriação, e o P3 passou a exigir "/sell recebidos ≥ assentos consumidos" (log completo).
  2. Em `P7.*.cortou`, o caminho (`/flight`, `/sell`, `/convert`) ia como argumento para o `jq.exe`, e o
     Git Bash o convertia num caminho do Windows: a contagem lida era 0. As contagens reais estão na
     própria saída (`/flight` 5, `/sell` 6, `/convert` 6) e cabiam nos limites, mas o critério passava
     sem medir.
- `propriedades-C-validacao/`: só as combinações (`testes-propriedades.sh C`), depois da correção 1:
  14 de 14.
