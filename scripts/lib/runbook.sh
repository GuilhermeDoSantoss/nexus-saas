# shellcheck shell=bash
#
# Reads the SQL of a runbook for the laboratories that execute it. Sourced, never executed.
#
# Why: a laboratory that carried its own copy of the SQL would prove the copy. With the block taken
# from the document, what runs is what a person would paste.

# The SQL block that follows the marker <!-- runbook:<name> --> in the document.
runbook_block() { # runbook_block <document> <name>
  awk -v marker="<!-- runbook:$2 -->" '
    $0 == marker { found = 1; next }
    found && /^```sql/ { inside = 1; next }
    inside && /^```/ { exit }
    inside { print }' "$1"
}
