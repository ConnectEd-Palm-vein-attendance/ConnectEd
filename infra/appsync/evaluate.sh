#!/usr/bin/env bash
# Runs every resolver and pipeline function in template.yaml through `aws appsync evaluate-code`,
# which executes it on the real APPSYNC_JS runtime without deploying anything or touching data.
# Run before deploying, e.g. in AWS CloudShell with both files uploaded:
#   bash evaluate.sh template.yaml
# Needs the aws CLI and node. The region can be changed with AWS_REGION.
set -u
TEMPLATE="${1:-$(dirname "$0")/template.yaml}"
[ -f "$TEMPLATE" ] || { echo "No such template: $TEMPLATE"; exit 1; }
TEMPLATE="$(cd "$(dirname "$TEMPLATE")" && pwd)/$(basename "$TEMPLATE")"
REGION="${AWS_REGION:-eu-north-1}"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT
cd "$WORK" || exit 1
failed=0

# The `Code: |` block of one resource.
code() {
  tr -d '\r' < "$TEMPLATE" | awk -v head="  $1:" '
    $0 == head { found = 1; next }
    found && !inside && /^  [A-Za-z]+:$/ { exit }
    found && /^      Code: \|$/ { inside = 1; next }
    inside && /^        / { print substr($0, 9); next }
    inside && /^[ ]*$/ { print ""; next }
    inside { exit }'
}

# Reads evaluate-code's reply: it passes when there is no error, or (where a refusal is expected)
# an error carrying that message and no code errors.
cat > verdict.cjs <<'JS'
const [name, wanted] = process.argv.slice(2)
const out = JSON.parse(require('fs').readFileSync('out.json', 'utf8'))
const got = out.error ? JSON.stringify(out.error) : null
const ok = wanted ? !!got && got.includes(wanted) && !(out.error.codeErrors ?? []).length : !got
console.log(`${ok ? 'ok  ' : 'FAIL'} ${name}${wanted ? ` (expected the refusal "${wanted}")` : ''}`)
console.log(`     ${(got ?? String(out.evaluationResult)).replace(/\s+/g, ' ').slice(0, 600)}`)
process.exitCode = ok ? 0 : 1
JS

# check <resource> <request|response> <context JSON> [expected refusal message]
check() {
  code "$1" > code.js
  if [ ! -s code.js ]; then echo "FAIL $1: no code found in the template"; failed=1; return; fi
  printf '%s' "$3" > context.json
  if ! aws appsync evaluate-code --region "$REGION" --runtime name=APPSYNC_JS,runtimeVersion=1.0.0 \
    --code file://code.js --context file://context.json --function "$2" --output json > out.json; then
    echo "FAIL $1 $2: the aws command failed"
    failed=1
    return
  fi
  node verdict.cjs "$1 $2" "${4:-}" || failed=1
}

STUDENT='{"schoolId":"CHECK","studentId":"CHECK-1","name":"Check Learner","classId":"CHECK-F1","admissionNo":"1","ifAbsent":true}'
UPDATE='{"schoolId":"CHECK","studentId":"CHECK-1","name":"Check Renamed","classId":"CHECK-F1","gender":null}'
CLASS='{"schoolId":"CHECK","classId":"CHECK-F1","name":"Form 1","form":1,"stream":""}'
MARK='{"schoolId":"CHECK","studentId":"CHECK-1","classId":"CHECK-F1","date":"2026-01-15","status":"PRESENT","captureMethod":"QR","capturedAt":"2026-01-15T08:00:00.500Z","clientMutationId":"check-1","captureDeviceId":"phone-check","syncAttemptCount":0}'
NOW='2026-01-15T08:00:01.000Z'

check UpsertStudent request "{\"arguments\":{\"input\":$STUDENT},\"stash\":{}}"
check UpsertStudent request "{\"arguments\":{\"input\":$UPDATE},\"stash\":{}}"
check UpsertStudent response "{\"arguments\":{\"input\":$STUDENT},\"stash\":{\"now\":\"$NOW\"},\"result\":{\"studentId\":\"CHECK-1\",\"updatedAt\":\"2026-01-01T00:00:00.000Z\"}}"
check ListStudents request '{"arguments":{"schoolId":"CHECK"}}'
check ListStudents response '{"arguments":{"schoolId":"CHECK"},"result":{"items":[],"nextToken":null}}'
check UpsertClass request "{\"arguments\":{\"input\":$CLASS}}"
check UpsertClass response "{\"arguments\":{\"input\":$CLASS},\"result\":$CLASS}"
check ListClasses request '{"arguments":{"schoolId":"CHECK"}}'
check ListClasses response '{"arguments":{"schoolId":"CHECK"},"result":{"items":[],"nextToken":null}}'
check MarkAttendance request "{\"arguments\":{\"input\":$MARK},\"stash\":{}}"
check MarkAttendance request "{\"arguments\":{\"input\":${MARK/PRESENT/HERE}},\"stash\":{}}" 'status must be'
check MarkAttendance request "{\"arguments\":{\"input\":${MARK/2026-01-15\",/2026-02-30\",}},\"stash\":{}}" 'real yyyy-mm-dd date'
check MarkAttendance response "{\"arguments\":{\"input\":$MARK},\"prev\":{\"result\":{\"clientMutationId\":\"check-1\",\"duplicate\":false,\"superseded\":false}}}"
check CheckStudent request "{\"arguments\":{\"input\":$MARK}}"
check CheckStudent response "{\"arguments\":{\"input\":$MARK},\"result\":{\"studentId\":\"CHECK-1\"}}"
check CheckStudent response "{\"arguments\":{\"input\":$MARK},\"result\":null}" 'no such learner'
check CheckClass request "{\"arguments\":{\"input\":$MARK}}"
check CheckClass response "{\"arguments\":{\"input\":$MARK},\"result\":{\"classId\":\"CHECK-F1\"}}"
check CheckClass response "{\"arguments\":{\"input\":$MARK},\"result\":null}" 'no such class'
check WriteMark request "{\"arguments\":{\"input\":$MARK},\"stash\":{}}"
check WriteMark response "{\"arguments\":{\"input\":$MARK},\"stash\":{\"syncedAt\":\"$NOW\"},\"result\":{\"syncedAt\":\"$NOW\"}}"
check WriteMark response "{\"arguments\":{\"input\":$MARK},\"stash\":{\"syncedAt\":\"$NOW\"},\"result\":{\"clientMutationId\":\"other\"},\"error\":{\"type\":\"DynamoDB:ConditionalCheckFailedException\",\"message\":\"refused\"}}"
check ListAttendanceChanges request '{"arguments":{"schoolId":"CHECK","after":"1768464000000"}}'
check ListAttendanceChanges response '{"arguments":{"schoolId":"CHECK"},"result":{"items":[],"nextToken":null}}'

if [ "$failed" = 0 ]; then echo "All checks passed."; else echo "SOME CHECKS FAILED: do not deploy."; fi
exit "$failed"
