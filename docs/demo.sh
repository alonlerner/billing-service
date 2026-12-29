#!/usr/bin/env bash
# Demo walk-through of the billing API against a local instance.
#
# Start the database and the app first:
#   docker compose up -d && ./mvnw spring-boot:run
# Then run one scenario:  bash docs/demo.sh 4      or all of them:  bash docs/demo.sh all
# Scenarios: 1 happy, 2 decline, 3 funds, 4 timeout, 5 cancel-period-end, 6 cancel-now, 7 history, 8 bad-input
# (needs curl and jq; BASE_URL overrides the address)
#
# Safe to run more than once: plan names and emails carry a suffix that changes per run and per scenario.
# Each scenario uses its own customer, because a customer can hold only one live subscription.
# Every request prints its HTTP status and body, so you can compare them with the comment above it.

set -u
BASE_URL="${BASE_URL:-http://localhost:8080}"
STARTED="$(date +%s)"
COUNT=0

# send METHOD PATH [JSON_BODY]: prints "HTTP <status>" and the pretty body, and leaves the body in $BODY.
send() {
  local method="$1" path="$2" data="${3:-}"
  local args=(-s -w '\n%{http_code}' -X "$method" "$BASE_URL$path")
  [ -n "$data" ] && args+=(-H 'Content-Type: application/json' -d "$data")
  local out
  out="$(curl "${args[@]}")"
  STATUS="${out##*$'\n'}"
  BODY="${out%$'\n'*}"
  echo "--> $method $path  =>  HTTP $STATUS"
  echo "$BODY" | jq . 2>/dev/null || echo "$BODY"
  echo
}

section() { printf '\n==================== %s ====================\n\n' "$1"; }
# id [JQ_PATH]: prints the ID in $BODY, or fails if there is none. Call it as X="$(id)" || exit 1.
id() {
  echo "$BODY" | jq -er "${1:-.id}" 2>/dev/null || { echo "Stopping: the last response has no ID." >&2; return 1; }
}

# new_plan NAME AMOUNT -> sets PLAN
new_plan() {
  send POST /v1/plans "{\"name\":\"$1 $RUN\",\"price\":{\"amount\":\"$2\",\"currency\":\"USD\"},\"interval\":\"MONTH\"}"
  PLAN="$(id)" || exit 1
}
# new_customer LABEL -> sets CUSTOMER
new_customer() {
  send POST /v1/customers "{\"name\":\"$1\",\"email\":\"$1-$RUN@example.com\"}"
  CUSTOMER="$(id)" || exit 1
}
# add_card TOKEN -> sets CARD
add_card() {
  send POST "/v1/customers/$CUSTOMER/payment-methods" "{\"token\":\"$1\"}"
  CARD="$(id)" || exit 1
}
subscribe_body() { echo "{\"customerId\":\"$CUSTOMER\",\"planId\":\"$PLAN\",\"paymentMethodId\":\"$CARD\"}"; }

# The customer's newest invoice: sets INVOICE (its id).
latest_invoice() {
  send GET "/v1/customers/$CUSTOMER/invoices"
  INVOICE="$(id '.data[0].id')" || exit 1
}

# ---------------------------------------------------------------------------------------------------------
# The shared "Pro" plan, created once per run, the first time a scenario needs it.
PRO=""
ensure_pro() {
  if [ -z "$PRO" ]; then
    section "Shared plan"
    # Expect 201 and a plan with status ACTIVE and price 10.00 USD, billed monthly.
    new_plan "Pro" "10.00"
    PRO="$PLAN"
  fi
  PLAN="$PRO"
}

s1() {
  ensure_pro
  section "1. Happy path"
  # Expect 201 with a customer id.
  new_customer happy
  # Expect 201 with a payment method (VISA, last four digits 4242). tok_visa is the always-succeeds test token.
  add_card tok_visa
  PLAN="$PRO"
  # Expect 201 (not 202) with the subscription ACTIVE, cancelAtPeriodEnd false and a currentPeriod of one month.
  send POST /v1/subscriptions "$(subscribe_body)"
  # Expect 200 with one invoice, status PAID, total 10.00 USD.
  latest_invoice
  # Expect 200 with the invoice PAID, a paidAt time, one line, and one attempt: status SUCCEEDED, attemptNumber 1,
  # no declineCode.
  send GET "/v1/invoices/$INVOICE"
}

s2() {
  ensure_pro
  section "2. Decline (tok_chargeDeclined)"
  new_customer decline
  add_card tok_chargeDeclined
  # Expect 400 problem+json with code payment.declined, declineCode card_declined, retryable false, and the
  # subscriptionId of the abandoned subscription.
  send POST /v1/subscriptions "$(subscribe_body)"
  DECLINED_SUB="$(echo "$BODY" | jq -r '.subscriptionId')"
  # Expect 200 with status INCOMPLETE_EXPIRED.
  send GET "/v1/subscriptions/$DECLINED_SUB"
  latest_invoice
  # Expect 200 with the invoice VOID and one attempt: status FAILED, declineCode card_declined, retryable false.
  send GET "/v1/invoices/$INVOICE"
}

s3() {
  ensure_pro
  section "3. Insufficient funds (tok_insufficientFunds)"
  new_customer funds
  add_card tok_insufficientFunds
  # Expect 400 problem+json with code payment.declined, declineCode insufficient_funds and retryable TRUE.
  send POST /v1/subscriptions "$(subscribe_body)"
  FUNDS_SUB="$(echo "$BODY" | jq -r '.subscriptionId')"
  # Expect 200 with status INCOMPLETE_EXPIRED, as for any decline.
  send GET "/v1/subscriptions/$FUNDS_SUB"
  latest_invoice
  # Expect 200 with the invoice VOID and one FAILED attempt: declineCode insufficient_funds, retryable true.
  send GET "/v1/invoices/$INVOICE"
}

s4() {
  ensure_pro
  section "4. Timeout (tok_chargeTimeout)"
  new_customer timeout
  add_card tok_chargeTimeout
  # Expect 202 (not 201): the outcome of the charge is unknown. Subscription status INCOMPLETE.
  send POST /v1/subscriptions "$(subscribe_body)"
  latest_invoice
  # Expect 200 with the invoice OPEN (no paidAt) and one attempt with status UNKNOWN, a completedAt time and
  # no declineCode.
  send GET "/v1/invoices/$INVOICE"
  # There is no endpoint that charges an invoice directly, so a second charge can only be tried through
  # a second subscribe. Expect 409 problem+json, code subscription.already_live: the INCOMPLETE subscription still
  # holds the customer's slot, and the invoice that has an unresolved attempt is not charged again.
  send POST /v1/subscriptions "$(subscribe_body)"
  # Expect 200 and still exactly one attempt (UNKNOWN) on the invoice: nothing was charged twice.
  send GET "/v1/invoices/$INVOICE"
}

s5() {
  ensure_pro
  section "5. Cancel at period end, then undo"
  new_customer cancelperiod
  add_card tok_visa
  send POST /v1/subscriptions "$(subscribe_body)"
  SUB="$(id)" || exit 1
  # Expect 200 with status still ACTIVE and cancelAtPeriodEnd true.
  send POST "/v1/subscriptions/$SUB/cancel" '{"when":"PERIOD_END"}'
  # Expect 409 problem+json with code subscription.cancel_already_scheduled (cancelling twice is refused).
  send POST "/v1/subscriptions/$SUB/cancel" '{"when":"PERIOD_END"}'
  # Expect 200 with status still ACTIVE and cancelAtPeriodEnd false.
  send POST "/v1/subscriptions/$SUB/undo-cancel"
  # Expect 409 problem+json with code subscription.cancel_not_scheduled (there is nothing left to undo).
  send POST "/v1/subscriptions/$SUB/undo-cancel"
}

s6() {
  ensure_pro
  section "6. Cancel now"
  new_customer cancelnow
  add_card tok_visa
  send POST /v1/subscriptions "$(subscribe_body)"
  SUB="$(id)" || exit 1
  # Expect 200 with status CANCELED and a canceledAt time.
  send POST "/v1/subscriptions/$SUB/cancel" '{"when":"NOW"}'
  # Expect 409 problem+json with code subscription.not_active.
  send POST "/v1/subscriptions/$SUB/cancel" '{"when":"NOW"}'
}

s7() {
  ensure_pro
  section "7. Billing history: a decline, then a successful retry"
  new_customer history
  add_card tok_chargeDeclined
  # Expect 400 payment.declined. This leaves a VOID invoice.
  send POST /v1/subscriptions "$(subscribe_body)"
  add_card tok_visa
  # Expect 201: the declined subscription no longer blocks the customer.
  send POST /v1/subscriptions "$(subscribe_body)"
  # Expect 200 with two invoices, newest first: PAID, then VOID.
  send GET "/v1/customers/$CUSTOMER/invoices"
  # Expect 200 with only the PAID invoice, and hasMore true.
  send GET "/v1/customers/$CUSTOMER/invoices?limit=1"
  NEWEST="$(id '.data[0].id')" || exit 1
  # Expect 200 with only the VOID invoice, and hasMore false.
  send GET "/v1/customers/$CUSTOMER/invoices?limit=1&startingAfter=$NEWEST"
}

s8() {
  ensure_pro
  section "8. Bad input"
  # Expect 400 problem+json with code money.too_many_decimals.
  send POST /v1/plans "{\"name\":\"Bad price $RUN\",\"price\":{\"amount\":\"12.345\",\"currency\":\"USD\"},\"interval\":\"MONTH\"}"

  # Expect 201 for the first customer, then 409 problem+json with code customer.email_taken for the second.
  send POST /v1/customers "{\"name\":\"Dup\",\"email\":\"dup-$RUN@example.com\"}"
  send POST /v1/customers "{\"name\":\"Dup again\",\"email\":\"dup-$RUN@example.com\"}"

  # Expect 201 for the plan, 200 for the archive (status ARCHIVED), then 409 problem+json with code
  # subscription.plan_archived when a customer subscribes to it.
  new_plan "Old" "5.00"
  OLD="$PLAN"
  send POST "/v1/plans/$OLD/archive"
  new_customer archived
  add_card tok_visa
  PLAN="$OLD"
  send POST /v1/subscriptions "$(subscribe_body)"

  # Expect 201 for the owner's card. Then a second customer tries to subscribe with that card:
  # 404 problem+json with code payment_method.not_found (a card is only visible to its own customer).
  new_customer owner
  add_card tok_visa
  OWNER_CARD="$CARD"
  new_customer thief
  CARD="$OWNER_CARD"
  PLAN="$PRO"
  send POST /v1/subscriptions "$(subscribe_body)"
}

# ---------------------------------------------------------------------------------------------------------
usage() {
  echo "Usage: bash docs/demo.sh <scenario>... | all"
  echo "  1 happy  2 decline  3 funds  4 timeout  5 cancel-period-end  6 cancel-now  7 history  8 bad-input"
}

[ $# -eq 0 ] && { usage; exit 1; }
command -v jq >/dev/null || { echo "jq is required but not installed." >&2; exit 1; }
curl -sf -o /dev/null "$BASE_URL/actuator/health" ||
  { echo "The app is not up and healthy at $BASE_URL. Start the database and the app first (see the top of this script)." >&2; exit 1; }

for arg in "$@"; do
  # A new suffix for each argument, so the same scenario can be given twice.
  COUNT=$((COUNT + 1))
  RUN="$STARTED-$COUNT"
  case "$arg" in
    1|happy) s1 ;;
    2|decline) s2 ;;
    3|funds) s3 ;;
    4|timeout) s4 ;;
    5|cancel-period-end) s5 ;;
    6|cancel-now) s6 ;;
    7|history) s7 ;;
    8|bad-input) s8 ;;
    all) s1; s2; s3; s4; s5; s6; s7; s8 ;;
    *) echo "Unknown scenario: $arg"; usage; exit 1 ;;
  esac
done

echo "Done."