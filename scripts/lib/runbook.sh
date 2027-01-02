# shellcheck shell=bash
#
# Lê o SQL de um roteiro para os laboratórios que o executam. É carregado com source, nunca
# executado.
#
# Por quê: um laboratório que levasse a própria cópia do SQL provaria a cópia. Com o bloco tirado do
# documento, o que roda é o que uma pessoa colaria.

# O bloco SQL que vem depois do marcador <!-- runbook:<name> --> no documento.
runbook_block() { # runbook_block <documento> <nome>
  awk -v marker="<!-- runbook:$2 -->" '
    $0 == marker { found = 1; next }
    found && /^```sql/ { inside = 1; next }
    inside && /^```/ { exit }
    inside { print }' "$1"
}
