#!/usr/bin/env bash
# Entradas de um usuário no Fidelity, contadas por cid (prova do "exatamente uma vez", P5).
# Uso: tests/parte2/scripts/pontos-por-cid.sh <user>
source "$(dirname "$0")/comum.sh"
[ $# -eq 1 ] || { sed -n '2,3p' "$ESTE"; exit 2; }
pontos_por_cid "$1"
