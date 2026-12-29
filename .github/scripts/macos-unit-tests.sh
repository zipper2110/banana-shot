#!/usr/bin/env bash
# The unit tests of the job macos-test (B-64 in docs/backlog.md).
#
# The test JVM on the macOS runner sometimes crashes in the thread "Java2D Queue Flusher", mostly in
# OverrideScoreDialogTest. Then surefire stops, and the later test classes do not run. So this script works in two parts:
#
# 1. The main tries. After a crash, the next try runs in a new JVM only the classes that did not finish, and not the
#    classes that crashed. So a class that always crashes cannot stop the other classes. There are at most MAX_TRIES
#    tries.
# 2. The solo runs. Each class that crashed runs again alone in its own JVM, after all other classes.
#
# The step is green only when each class has a result: the last main try ran to its end, no solo run crashed, and no
# report has a failure or an error. Each crash stays visible: a warning on the run and a line in the job summary name
# the try, the class and the exit code. The summary names each class that crashed, also when it passed alone later.
# The time limit is the timeout of the job.
#
# .github/scripts/macos-unit-tests.test.sh tests this script with a fake Maven (the variable MVN).
set -u -o pipefail

MAX_TRIES=3
MVN="${MVN:-mvn}"
# The first Python that runs ("python3" on Windows can be a stub that only opens the Store).
PYTHON=""
for candidate in python3 python; do
    if "$candidate" -c "" > /dev/null 2>&1; then
        PYTHON="$candidate"
        break
    fi
done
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

# The surefire pattern of a class: org.litvin.FooTest -> org/litvin/FooTest.java
pattern_of() {
    echo "${1//.//}.java"
}

has_report() {
    [ -f "$REPORTS/TEST-$1.xml" ]
}

# Prints the class that crashed the JVM in log $1 (empty when surefire does not name it). Exit code 1: no crash.
crash_in() {
    grep -q "The forked VM terminated without properly saying goodbye" "$1" || return 1
    grep -A1 "Crashed tests:" "$1" | sed -n '2p' | sed 's/^\[ERROR\] *//' | tr -d '\r'
}

exit_code_in() {
    grep -m1 -o "Process Exit Code: [0-9]*" "$1" | grep -o "[0-9]*$"
}

# The bash 3.2 of macOS stops on an empty array with "set -u", so each loop over an array uses ${a[@]+"${a[@]}"}.
crashed_classes=()

# ---------- 1. The main tries ----------
try=1
complete=1
while :; do
    log="$LOGS/try$try.log"
    if [ "$try" -eq 1 ]; then
        "$MVN" "${ARGS[@]}" test 2>&1 | tee "$log"
    else
        # Not again: a class with a report (it finished in an earlier try), and a class that crashed (it runs alone
        # in part 2). surefire:test does not compile again.
        skip_file="$LOGS/skip-before-try$try.txt"
        {
            echo '**/*$*'
            for report in "$REPORTS"/TEST-*.xml; do
                [ -f "$report" ] || continue
                name=$(basename "$report" .xml)
                pattern_of "${name#TEST-}"
            done
            for class in ${crashed_classes[@]+"${crashed_classes[@]}"}; do
                pattern_of "$class"
            done
        } > "$skip_file"
        "$MVN" "${ARGS[@]}" surefire:test "-Dsurefire.excludesFile=$skip_file" -DfailIfNoTests=false 2>&1 | tee "$log"
    fi
    rc=$?
    crashed=$(crash_in "$log") || break
    code=$(exit_code_in "$log")
    text="Try $try of the unit tests crashed (exit code ${code:-unknown}) in ${crashed:-an unknown class}."
    echo "::warning title=B-64 JVM crash::$text"
    note "⚠ B-64: $text"
    if [ -n "$crashed" ]; then
        crashed_classes+=("$crashed")
    fi
    if [ "$try" -ge "$MAX_TRIES" ]; then
        note "❌ B-64: all $MAX_TRIES tries crashed. The classes after the last crash did not run."
        complete=0
        break
    fi
    try=$((try + 1))
done

# ---------- 2. The solo runs ----------
solo_failed=0
crash_lines=()
for class in ${crashed_classes[@]+"${crashed_classes[@]}"}; do
    if has_report "$class"; then
        continue # The class is two times in the list. It has its result from its first solo run.
    fi
    log="$LOGS/alone-$class.log"
    "$MVN" "${ARGS[@]}" surefire:test "-Dtest=$class" -DfailIfNoTests=false 2>&1 | tee "$log"
    solo_rc=$?
    if crash_in "$log" > /dev/null; then
        code=$(exit_code_in "$log")
        text="$class crashed again when it ran alone (exit code ${code:-unknown}). It has no result."
        echo "::error title=B-64 JVM crash::$text"
        note "❌ B-64: $text"
        crash_lines+=("$class: crashed again alone, no result")
        solo_failed=1
    elif [ "$solo_rc" -ne 0 ] || ! has_report "$class"; then
        crash_lines+=("$class: ran alone, with failures or errors")
        solo_failed=1
    else
        crash_lines+=("$class: passed alone")
    fi
done

# ---------- The result ----------
# The total of all reports: each class has one report, from the try or the solo run in which it finished.
totals=$("$PYTHON" - "$REPORTS" <<'EOF'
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
totals=${totals//$'\r'/}
read -r classes tests failures errors skipped <<< "$totals"
if [ -z "${skipped:-}" ]; then
    # No count is no result: the step is never green with no count of the reports.
    note "❌ The script could not count the test reports (no Python?)."
    exit 1
fi
note "Unit tests on macOS: $classes classes, $tests tests, $failures failures, $errors errors, $skipped skipped, in $try tries and ${#crash_lines[@]} solo runs."
if [ "${#crash_lines[@]}" -gt 0 ]; then
    note "Classes that crashed the JVM (B-64):"
    for line in "${crash_lines[@]}"; do
        note "- $line"
    done
fi
if [ "$complete" -eq 0 ] || [ "$solo_failed" -ne 0 ]; then
    exit 1
fi
if [ "$rc" -ne 0 ]; then
    exit "$rc"
fi
if [ "$((failures + errors))" -ne 0 ]; then
    exit 1
fi
