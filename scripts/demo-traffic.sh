#!/usr/bin/env bash
# Send a few questions to the Java agent so every backend gets traces to show.
#   ./scripts/demo-traffic.sh [base-url]
set -euo pipefail

BASE="${1:-http://localhost:8080}"
SESSION="demo-$(date +%s)"

questions=(
  "What is the balance on ACC-1001?"
  "Show my recent transactions on ACC-1001."
  "How much is my EUR account worth in SEK?"
  "Convert 500 SEK to INR."
  "What is the balance on ACC-9999?"
)

for q in "${questions[@]}"; do
  echo "> $q"
  curl -s -X POST "$BASE/api/chat" \
    -H 'Content-Type: application/json' \
    -d "$(printf '{"sessionId":"%s","userId":"demo-user","message":"%s"}' "$SESSION" "$q")"
  echo -e "\n"
done

echo "Done. Session id: $SESSION"
