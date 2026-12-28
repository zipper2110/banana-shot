#!/usr/bin/env bash
# The unit tests of the job macos-test (B-64 in docs/backlog.md).
#
# The test JVM on the macOS runner sometimes crashes in the thread "Java2D Queue Flusher", mostly in
# OverrideScoreDialogTest. Then surefire stops, and the later test classes do not run. After a crash, this script
# runs the test classes that did not finish (also the crashed class) in a new JVM, at most MAX_TRIES times in all.
# The step is green only when the last try ran to its end with no crash, and no report has a failure or an error.
# Each crash stays visible: a warning on the run and a line in the job summary name the try, the class and the exit
# code. The step fails when all tries crash.
set -u -o pipefail

MAX_TRIES=3
# The JVM of the unit tests uses the OpenGL pipeline, not Metal (B-64). Not JAVA_TOOL_OPTIONS: its "Picked up" line
# goes into the output of the child processes of the tests (InstanceLockTest).
ARGS=(-B "-Dsurefire.extraArgLine=-Dsun.java2d.metal=false")
REPORTS=target/surefire-reports
LOGS="${RUNNER_TEMP:-target}/unit-tests"
SUMMARY="${GITHUB_STEP_SUMMARY:-/dev/null}"
mkdir -p "$LOGS"

note() {
    echo "$1"
    echo "$1" >> "$SUMMARY"
}

try=1
while :; do
    log="$LOGS/try$try.log"
    if [ "$try" -eq 1 ]; then
        mvn "${ARGS[@]}" test 2>&1 | tee "$log"
    else
        # A class with a report finished in an earlier try. surefire:test does not compile again.
        done_file="$LOGS/done-before-try$try.txt"
        {
            echo '**/*$*'
            for report in "$REPORTS"/TEST-*.xml; do
                [ -f "$report" ] || continue
                name=$(basename "$report" .xml)
                name=${name#TEST-}
                echo "${name//.//}.java"
            done
        } > "$done_file"
        mvn "${ARGS[@]}" surefire:test "-Dsurefire.excludesFile=$done_file" -DfailIfNoTests=false 2>&1 | tee "$log"
    fi
    rc=$?
    grep -q "The forked VM terminated without properly saying goodbye" "$log" || break
    crashed=$(grep -A1 "Crashed tests:" "$log" | sed -n '2p' | sed 's/^\[ERROR\] *//')
    code=$(grep -m1 -o "Process Exit Code: [0-9]*" "$log" | grep -o "[0-9]*$")
    text="Try $try of the unit tests crashed (exit code ${code:-unknown}) in ${crashed:-an unknown class}."
    echo "::warning title=B-64 JVM crash::$text"
    note "⚠ B-64: $text"
    if [ "$try" -ge "$MAX_TRIES" ]; then
        note "❌ B-64: all $MAX_TRIES tries crashed. The classes after the last crash did not run."
        exit 1
    fi
    try=$((try + 1))
done

# The total of all reports: each class has one report, from the try in which it finished.
totals=$(python3 - "$REPORTS" <<'EOF'
import glob, sys
import xml.etree.ElementTree as ET
classes = tests = failures = errors = skipped = 0
for path in glob.glob(sys.argv[1] + "/TEST-*.xml"):
    suite = ET.parse(path).getroot()
    classes += 1
    tests += int(suite.get("tests", 0))
    failures += int(suite.get("failures", 0))
    errors += int(suite.get("errors", 0))
    skipped += int(suite.get("skipped", 0))
print(classes, tests, failures, errors, skipped)
EOF
)
read -r classes tests failures errors skipped <<< "$totals"
note "Unit tests on macOS: $classes classes, $tests tests, $failures failures, $errors errors, $skipped skipped, in $try tries."
if [ "$rc" -ne 0 ]; then
    exit "$rc"
fi
if [ "$((failures + errors))" -ne 0 ]; then
    exit 1
fi
