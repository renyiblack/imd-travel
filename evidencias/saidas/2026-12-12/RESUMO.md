| Métrica | baseline-1 | baseline-2 | baseline-3 | **BASELINE (mediana)** | fault-tolerant-1 | fault-tolerant-2 | fault-tolerant-3 | **FAULT-TOLERANT (mediana)** |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| Compras tentadas | 150 | 150 | 150 | **150** | 150 | 150 | 150 | **150** |
| Concluídas (201) | 73 | 56 | 91 | **73** | 64 | 88 | 39 | **64** |
| 201 com valor válido (taxa em [5,0 ; 6,0]) | 53 | 44 | 73 | **53** | 64 | 88 | 39 | **64** |
| 200 (venda não confirmada; só existe na FT) | 0 | 0 | 0 | **0** | 21 | 19 | 30 | **21** |
| 409 | 0 | 0 | 0 | **0** | 0 | 0 | 0 | **0** |
| 500 | 77 | 94 | 59 | **77** | 65 | 43 | 81 | **65** |
| 502 | 0 | 0 | 0 | **0** | 0 | 0 | 0 | **0** |
| 503 | 0 | 0 | 0 | **0** | 0 | 0 | 0 | **0** |
| 504 | 0 | 0 | 0 | **0** | 0 | 0 | 0 | **0** |
| Sem resposta (curl > 60 s) | 0 | 0 | 0 | **0** | 0 | 0 | 0 | **0** |
| Tempo médio (s) | 2.576 | 3.204 | 2.798 | **2.798** | 0.644 | 0.726 | 0.653 | **0.653** |
| Tempo p95 (s) | 6.849 | 9.094 | 6.592 | **6.849** | 2.519 | 2.517 | 2.527 | **2.519** |
| Tempo máximo (s) | 10.122 | 10.084 | 9.649 | **10.084** | 2.531 | 2.538 | 2.536 | **2.536** |
| Compras acima do prazo total (5 s) | 26 | 41 | 29 | **29** | 0 | 0 | 0 | **0** |
| Concorrência máxima (compras em voo) | 16 | 20 | 14 | **16** | 6 | 6 | 6 | **6** |
| Vendas registradas em /sales | 73 | 56 | 91 | **73** | 85 | 107 | 69 | **85** |
| Vendas com valor inválido em /sales | 20 | 12 | 18 | **18** | 0 | 0 | 0 | **0** |
| Valores inválidos devolvidos ao cliente | 20 | 12 | 18 | **18** | 0 | 0 | 0 | **0** |
| Assentos consumidos (estoque) | 140 | 142 | 145 | **142** | 85 | 107 | 69 | **85** |
| Assentos consumidos sem venda registrada | 67 | 86 | 54 | **67** | 0 | 0 | 0 | **0** |
| Bônus devidos (/sell 201) | 113 | 66 | 128 | **113** | 64 | 88 | 39 | **64** |
| Bônus creditados | 73 | 56 | 91 | **73** | 64 | 88 | 39 | **64** |
| Bônus devidos e não creditados | 40 | 10 | 37 | **37** | 0 | 0 | 0 | **0** |
| Bônus duplicados | 0 | 0 | 0 | **0** | 0 | 0 | 0 | **0** |
| Bônus pendentes no fim (/status) | – | – | – | **–** | 0 | 0 | 0 | **0** |
| Erro ao cliente com assento vendido (P4) | 67 | 86 | 54 | **67** | 0 | 0 | 0 | **0** |
| cids com mais de um /sell (P3) | 0 | 0 | 0 | **0** | 0 | 0 | 0 | **0** |
| Janelas de Tempo abertas (/flight) | 6 | 5 | 7 | **6** | 3 | 4 | 3 | **3** |
| Janelas de Omissão abertas (/sell) | 3 | 7 | 5 | **5** | 4 | 3 | 5 | **4** |
| Respostas corrompidas (/convert) | 41 | 33 | 37 | **37** | 17 | 24 | 16 | **17** |
| Crashes do Fidelity (/bonus) | 4 | 2 | 3 | **3** | 3 | 1 | 2 | **2** |
| Chamadas recebidas: GET /flight | 150 | 150 | 150 | **150** | 99 | 74 | 105 | **99** |
| Chamadas recebidas: POST /sell | 140 | 142 | 145 | **142** | 85 | 107 | 69 | **85** |
| Chamadas recebidas: GET /convert | 150 | 150 | 150 | **150** | 68 | 87 | 67 | **68** |
| Chamadas recebidas: POST /bonus | 77 | 58 | 94 | **77** | 67 | 89 | 41 | **67** |
| Chamadas recebidas: GET /points | 0 | 0 | 0 | **0** | 4 | 2 | 3 | **3** |
| M1 chamadas cortadas pelo timeout (chamada.timeout) | 0 | 0 | 0 | **0** | 22 | 22 | 26 | **22** |
| M4 compras salvas pela 2ª tentativa do /convert | 0 | 0 | 0 | **0** | 4 | 10 | 3 | **4** |
| M5 compras com o último valor bom da taxa (taxa.cache_usada) | 0 | 0 | 0 | **0** | 106 | 107 | 123 | **107** |
| M6 compras com o preço do cache (voo.cache_usado) | 0 | 0 | 0 | **0** | 50 | 91 | 57 | **57** |
| M7 preços preenchidos pela resposta atrasada (voo.preenchido) | 0 | 0 | 0 | **0** | 3 | 4 | 3 | **3** |
| M9 /sell sem resposta → 200, sem repetir (venda.nao_confirmada) | 0 | 0 | 0 | **0** | 21 | 19 | 30 | **21** |
| M11 bônus que foram para o outbox (bonus.pendente_registrado) | 0 | 0 | 0 | **0** | 37 | 36 | 24 | **36** |
| M11/M12 bônus entregues pelo worker (bonus.entregue) | 0 | 0 | 0 | **0** | 37 | 36 | 24 | **36** |
| M13 aberturas de disjuntor (disjuntor.aberto) | 0 | 0 | 0 | **0** | 18 | 18 | 16 | **18** |
| M13 chamadas recusadas pelo disjuntor (disjuntor.chamada_recusada) | 0 | 0 | 0 | **0** | 250 | 263 | 274 | **263** |
