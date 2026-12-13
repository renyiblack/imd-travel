#!/usr/bin/env bash
# Duas falhas ao mesmo tempo: roda o cenario.sh do professor (sem alterá-lo) com uma falha extra no
# ambiente da recriação das dependências, e no fim recria as três sem falha.
# Uso: FALHAS_EXTRA="FAULT_CONVERT_P=1 FAULT_CONVERT_TTL_SEC=0" tests/parte2/scripts/cenario-combinado.sh tempo 1 8 [compras]
# (os argumentos são os do cenario.sh; FALHAS_EXTRA é obrigatória)
source "$(dirname "$0")/comum.sh"
[ -n "${FALHAS_EXTRA:-}" ] || { sed -n '2,5p' "$ESTE"; exit 2; }
copia="$(mktemp)"
# A cópia: roda a partir da raiz, soma FALHAS_EXTRA ao env da falha e, no fim, recria as três.
tr -d '\r' < cenario.sh \
  | sed -e "s|^cd \"\$(dirname \"\$0\")\"|cd \"$RAIZ\"|" \
        -e 's|^\[ -n "\$SVC" \] && FALHA_ENV="FAULT_\${VAR}_P=\${P} FAULT_\${VAR}_TTL_SEC=\${TTL}"|&\nFALHA_ENV="$FALHA_ENV ${FALHAS_EXTRA:-}"|' \
        -e 's|        docker compose up -d --wait "\$SVC" >/dev/null 2>&1|        docker compose up -d --wait airlineshub exchange fidelity >/dev/null 2>\&1|' > "$copia"
bash "$copia" "$@"; st=$?
rm -f "$copia"; exit $st
