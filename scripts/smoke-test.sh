#!/usr/bin/env bash
# API smoke test of formation-app (docs/SMOKE_TEST.md). Needs the stack running
# (docker compose up -d --build) and .env filled (ADMIN_KEY is read from it).
# Creates its own accounts and formations, with a timestamp in every e-mail, so it can run again.
#   ./scripts/smoke-test.sh            # API at http://localhost:8180
#   API=http://localhost:8180 ./scripts/smoke-test.sh
set -uo pipefail
cd "$(dirname "$0")/.."

API=${API:-http://localhost:8180}
ADMIN_KEY=$(grep -E '^ADMIN_KEY=' .env | head -1 | cut -d= -f2- | sed -e 's/^"//' -e 's/"$//')
PDF=docs/smoke/cours-test.pdf
STAMP=$(date +%s)
PASS="Smoke-$STAMP-pw"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT
FAILED=0

# req METHOD PATH TOKEN [JSON]  ->  $CODE, $BODY
req() {
  local args=(-s -o "$TMP/body" -w '%{http_code}' -X "$1" "$API$2")
  [ -n "$3" ] && args+=(-H "Authorization: Bearer $3")
  [ -n "${4:-}" ] && args+=(-H 'Content-Type: application/json' --data "$4")
  CODE=$(curl "${args[@]}")
  BODY=$(cat "$TMP/body")
}
# field EXPR: a value of the last JSON body, e.g. field "d['accessToken']"
field() { printf '%s' "$BODY" | python3 -c "import json,sys; d=json.load(sys.stdin); print($1)"; }
check() { # check WANTED_CODE "what it shows"
  if [ "$CODE" = "$1" ]; then echo "PASS  $2"; else echo "FAIL  $2: HTTP $CODE (wanted $1) $BODY"; FAILED=$((FAILED + 1)); fi
}
login() { req POST /api/auth/login "" "{\"email\":\"$1\",\"password\":\"$2\"}"; }

echo "== formation-app smoke test against $API"

req GET /actuator/health ""
check 200 "the backend is up"
echo "      health: $BODY"

# 1. register + login (the platform owner)
ADMIN="admin-$STAMP@smoke.test"
req POST /api/auth/register-admin "" "{\"admin_key\":\"$ADMIN_KEY\",\"firstName\":\"Admin\",\"lastName\":\"Smoke\",\"email\":\"$ADMIN\",\"password\":\"$PASS\"}"
check 200 "register the SUPER_ADMIN with ADMIN_KEY"
login "$ADMIN" "$PASS"; check 200 "log in"
ADMIN_AT=$(field "d['accessToken']"); ADMIN_RT=$(field "d['refreshToken']")

# 2. token refresh (rotation)
req POST /api/auth/refresh "" "{\"refreshToken\":\"$ADMIN_RT\"}"; check 200 "refresh the session"
NEW_RT=$(field "d['refreshToken']")
[ "$NEW_RT" != "$ADMIN_RT" ] && echo "PASS  the refresh token was rotated" || { echo "FAIL  the refresh token was not rotated"; FAILED=$((FAILED + 1)); }
req POST /api/auth/refresh "" "{\"refreshToken\":\"$ADMIN_RT\"}"; check 401 "the old refresh token no longer works"
ADMIN_AT=$(curl -s -X POST "$API/api/auth/refresh" -H 'Content-Type: application/json' --data "{\"refreshToken\":\"$NEW_RT\"}" | python3 -c "import json,sys; print(json.load(sys.stdin)['accessToken'])")

# 3. create a formation (tenant) with its owner
OWNER="owner-$STAMP@smoke.test"
req POST /api/admin/formations "$ADMIN_AT" "{\"name\":\"Smoke $STAMP\",\"owner\":{\"firstName\":\"Fatima\",\"lastName\":\"Formatrice\",\"email\":\"$OWNER\",\"password\":\"$PASS\"}}"
check 201 "create a formation with its owner"
login "$OWNER" "$PASS"; check 200 "the owner logs in"
OWNER_AT=$(field "d['accessToken']")

# 4. add a student (the owner creates the account), then onboard them with a login link
STUDENT="student-$STAMP@smoke.test"
req POST /api/v1/members "$OWNER_AT" "{\"firstName\":\"Yassine\",\"lastName\":\"Etudiant\",\"email\":\"$STUDENT\",\"password\":\"$PASS\",\"role\":\"STUDENT\"}"
check 201 "the owner adds a student"
STUDENT_ID=$(field "d['id']")
req POST "/api/v1/members/$STUDENT_ID/login-link" "$OWNER_AT"; check 201 "the owner makes a login link for the student"
LINK=$(field "d['token']")
req POST /api/auth/link "" "{\"token\":\"$LINK\"}"; check 200 "the student signs in with the link"
[ "$(field "d['mustChangePassword']")" = "True" ] && echo "PASS  a password is due after the link" || { echo "FAIL  no password due after the link"; FAILED=$((FAILED + 1)); }
LINK_AT=$(field "d['accessToken']")
req POST /api/auth/link "" "{\"token\":\"$LINK\"}"; check 401 "the link works only once"
req GET /api/v1/files "$LINK_AT"; check 403 "nothing else works before the password"
STUDENT_PASS="$PASS-2"
req POST /api/v1/users/me/first-password "$LINK_AT" "{\"newPassword\":\"$STUDENT_PASS\"}"; check 200 "the student chooses a password"

# 5. upload a PDF and open it
UP_CODE=$(curl -s -o "$TMP/body" -w '%{http_code}' -X POST "$API/api/v1/files/upload" -H "Authorization: Bearer $OWNER_AT" \
  -F "file=@$PDF;type=application/pdf" -F "title=Cours test deshydratation")
CODE=$UP_CODE; BODY=$(cat "$TMP/body"); check 200 "the owner uploads a PDF"
FILE_ID=$(field "d['files'][0]['id']")
OPEN_CODE=$(curl -s -o "$TMP/file.pdf" -w '%{http_code}' "$API/api/v1/files/id/$FILE_ID" -H "Authorization: Bearer $OWNER_AT")
CODE=$OPEN_CODE; BODY=""; check 200 "the owner opens the PDF"
cmp -s "$TMP/file.pdf" "$PDF" && echo "PASS  the PDF comes back byte for byte" || { echo "FAIL  the PDF that came back differs"; FAILED=$((FAILED + 1)); }

# 6. a STUDENT cannot upload documents or manage members, but reads the formation's documents
login "$STUDENT" "$STUDENT_PASS"; check 200 "the student logs in with their password"
STUDENT_AT=$(field "d['accessToken']")
CODE=$(curl -s -o "$TMP/body" -w '%{http_code}' -X POST "$API/api/v1/files/upload" -H "Authorization: Bearer $STUDENT_AT" -F "file=@$PDF;type=application/pdf")
BODY=$(cat "$TMP/body"); check 403 "a student cannot upload documents"
req GET /api/v1/members "$STUDENT_AT"; check 403 "a student cannot manage members"
req POST /api/v1/members "$STUDENT_AT" "{\"firstName\":\"X\",\"lastName\":\"Y\",\"email\":\"x-$STAMP@smoke.test\",\"password\":\"$PASS\",\"role\":\"STUDENT\"}"
check 403 "a student cannot create members"
req GET /api/v1/files "$STUDENT_AT"; check 200 "the student lists the documents"
printf '%s' "$BODY" | grep -q "$FILE_ID" && echo "PASS  the student sees the uploaded PDF" || { echo "FAIL  the student does not see the PDF"; FAILED=$((FAILED + 1)); }

# 7. one RAG question (the PDF is embedded in the background: wait for it)
for i in $(seq 1 30); do
  req POST /api/v1/ask "$STUDENT_AT" '{"question":"Quels sont les signes cliniques de la deshydratation ?"}'
  [ "$CODE" != 404 ] && break
  sleep 2
done
check 200 "the student asks the Q&A a question"
echo "      answer: $(field "d['answer'][0]['answer']" 2>/dev/null | head -3)"

# 8. tenant isolation: the owner of another formation gets 404
OWNER_B="owner-b-$STAMP@smoke.test"
req POST /api/admin/formations "$ADMIN_AT" "{\"name\":\"Smoke B $STAMP\",\"owner\":{\"firstName\":\"Karim\",\"lastName\":\"Autre\",\"email\":\"$OWNER_B\",\"password\":\"$PASS\"}}"
check 201 "create a second formation"
login "$OWNER_B" "$PASS"; OWNER_B_AT=$(field "d['accessToken']")
req GET "/api/v1/files/id/$FILE_ID" "$OWNER_B_AT"; check 404 "formation B cannot open formation A's document"
req GET "/api/v1/members/$STUDENT_ID" "$OWNER_B_AT"; check 404 "formation B cannot see formation A's student"
req GET /api/admin/formations "$STUDENT_AT"; check 403 "a student cannot reach the admin endpoints"

echo
if [ "$FAILED" = 0 ]; then echo "SMOKE TEST PASSED"; else echo "SMOKE TEST FAILED: $FAILED check(s)"; exit 1; fi
