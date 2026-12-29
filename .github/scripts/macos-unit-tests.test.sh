#!/usr/bin/env bash
# Tests .github/scripts/macos-unit-tests.sh (B-64) with a fake Maven. The fake Maven "runs" the test classes of the
# variable CLASSES in order, as surefire does in one JVM:
# - a class in ALWAYS_CRASH crashes the JVM each time,
# - a class in CRASH_ONCE crashes the JVM in its first run only,
# - a class in FAILING has a failed test,
# - each other class writes a report with one passed test.
# A crash prints the lines of surefire that the script reads, and stops the run. Run: bash macos-unit-tests.test.sh
set -u -o pipefail

HERE="$(cd "$(dirname "$0")" && pwd)"
SCRIPT="$HERE/macos-unit-tests.sh"
WORK="$(mktemp -d)"
trap 'rm -rf "$WORK"' EXIT

cat > "$WORK/fake-mvn" <<'EOF'
#!/usr/bin/env bash
# The fake Maven. It reads the goal and -Dsurefire.excludesFile / -Dtest from its arguments.
set -u
mkdir -p target/surefire-reports
skip_file=""; only=""; any_failure=0
for arg in "$@"; do
    case "$arg" in
        -Dsurefire.excludesFile=*) skip_file="${arg#*=}" ;;
        -Dtest=*) only="${arg#*=}" ;;
    esac
done
contains() { case " $1 " in *" $2 "*) return 0 ;; esac; return 1; }
for class in $CLASSES; do
    if [ -n "$only" ] && [ "$class" != "$only" ]; then continue; fi
    if [ -n "$skip_file" ] && grep -qxF "${class//.//}.java" "$skip_file"; then continue; fi
    echo "[INFO] Running $class"
    crash=0
    if contains "$ALWAYS_CRASH" "$class"; then crash=1; fi
    if contains "$CRASH_ONCE" "$class" && [ ! -f "crashed-once-$class" ]; then
        touch "crashed-once-$class"
        crash=1
    fi
    if [ "$crash" -eq 1 ]; then
        echo "[ERROR] Crashed tests:"
        echo "[ERROR] $class"
        echo "[ERROR] org.apache.maven.surefire.booter.SurefireBooterForkException: The forked VM terminated without properly saying goodbye. VM crash or System.exit called?"
        echo "[ERROR] Process Exit Code: 134"
        exit 1
    fi
    failures=0
    if contains "$FAILING" "$class"; then failures=1; any_failure=1; fi
    echo "<testsuite name=\"$class\" tests=\"1\" failures=\"$failures\" errors=\"0\" skipped=\"0\"/>" \
        > "target/surefire-reports/TEST-$class.xml"
done
exit "$any_failure"
EOF
chmod +x "$WORK/fake-mvn"

failed=0
case_no=0

# run_case NAME CLASSES ALWAYS_CRASH CRASH_ONCE FAILING EXPECTED_EXIT EXPECTED_REPORTS SUMMARY_MUST_HAVE...
run_case() {
    local name="$1" classes="$2" always="$3" once="$4" failing="$5" want_exit="$6" want_reports="$7"
    shift 7
    case_no=$((case_no + 1))
    local dir="$WORK/case$case_no"
    mkdir -p "$dir/temp"
    : > "$dir/summary.md"
    (
        cd "$dir" &&
        CLASSES="$classes" ALWAYS_CRASH="$always" CRASH_ONCE="$once" FAILING="$failing" MVN="$WORK/fake-mvn" \
            RUNNER_TEMP="$dir/temp" GITHUB_STEP_SUMMARY="$dir/summary.md" bash "$SCRIPT"
    ) > "$dir/out.log" 2>&1
    local got_exit=$?
    local got_reports
    got_reports=$(cd "$dir/target/surefire-reports" 2>/dev/null && ls TEST-*.xml 2>/dev/null | sed 's/^TEST-//; s/\.xml$//' | sort | tr '\n' ' ')
    local ok=1
    if [ "$want_exit" = "0" ] && [ "$got_exit" -ne 0 ]; then ok=0; fi
    if [ "$want_exit" != "0" ] && [ "$got_exit" -eq 0 ]; then ok=0; fi
    if [ "$got_reports" != "$want_reports " ]; then ok=0; fi
    local text
    for text in "$@"; do
        grep -qF -- "$text" "$dir/summary.md" || { ok=0; echo "  missing in the summary: $text"; }
    done
    if [ "$ok" -eq 1 ]; then
        echo "ok - $name"
    else
        echo "FAILED - $name"
        echo "  exit code: $got_exit (expected ${want_exit/1/not 0}); reports: '$got_reports' (expected '$want_reports ')"
        sed 's/^/  | /' "$dir/summary.md"
        failed=1
    fi
}

run_case "no crash: green, one try" \
    "t.A t.B t.C t.D" "" "" "" 0 "t.A t.B t.C t.D" \
    "Unit tests on macOS: 4 classes, 4 tests, 0 failures, 0 errors, 0 skipped, in 1 tries and 0 solo runs."

run_case "a class crashes once: the others run first, the class passes alone, green" \
    "t.A t.B t.C t.D" "" "t.B" "" 0 "t.A t.B t.C t.D" \
    "Try 1 of the unit tests crashed (exit code 134) in t.B." \
    "in 2 tries and 1 solo runs." \
    "- t.B: passed alone"

run_case "a class always crashes: all other classes have a result, red, the class is named" \
    "t.A t.B t.C t.D" "t.B" "" "" 1 "t.A t.C t.D" \
    "Unit tests on macOS: 3 classes" \
    "t.B crashed again when it ran alone (exit code 134). It has no result." \
    "- t.B: crashed again alone, no result"

run_case "the first class always crashes: the other classes still run" \
    "t.A t.B t.C" "t.A" "" "" 1 "t.B t.C" \
    "- t.A: crashed again alone, no result"

run_case "two classes crash once each: green, both are named" \
    "t.A t.B t.C t.D" "" "t.A t.C" "" 0 "t.A t.B t.C t.D" \
    "in 3 tries and 2 solo runs." \
    "- t.A: passed alone" \
    "- t.C: passed alone"

run_case "three tries crash: the limit stops the tries, red, never green" \
    "t.A t.B t.C t.D t.E" "t.B t.C t.D" "" "" 1 "t.A" \
    "all 3 tries crashed. The classes after the last crash did not run." \
    "- t.D: crashed again alone, no result"

run_case "a failed test with no crash: red" \
    "t.A t.B t.C" "" "" "t.B" 1 "t.A t.B t.C" \
    "1 failures"

run_case "a crash and a failed test in a later class: red" \
    "t.A t.B t.C" "" "t.A" "t.C" 1 "t.A t.B t.C" \
    "- t.A: passed alone"

if [ "$failed" -ne 0 ]; then
    echo "Some cases failed."
    exit 1
fi
echo "All $case_no cases passed."
