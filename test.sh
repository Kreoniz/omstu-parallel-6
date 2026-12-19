#!/bin/sh
set -eu
cd "$(dirname "$0")"
variant=${1:-2}
lab=$variant
case "$variant" in
    2|3|4|5|6) classes=build/lab$lab; main_class=lab$lab.Main ;;
    3-optimized) lab=3; classes=build/lab3-optimized; main_class=lab3.MainOptimized ;;
    7|8) classes='target/parallel-labs.jar:target/dependency/*'; main_class=lab$lab.Main ;;
    9) classes='spark/target/classes:spark/target/dependency/*'; main_class=lab9.Main ;;
    9-flink) lab=9; classes='flink/target/classes:flink/target/dependency/*'; main_class=lab9flink.Main ;;
    *) echo 'Номер лабораторной должен быть от 2 до 9' >&2; exit 1 ;;
esac
mkdir -p build
test_dir=$(mktemp -d "build/lab$lab-test.XXXXXX")
trap 'rm -rf "$test_dir"' EXIT HUP INT TERM

run_lab() {
    timeout 60s java -Xmx1536m -cp "$classes" "$main_class" "$@"
}

if [ "$lab" = 3 ]; then
    cat > "$test_dir/expected.txt" <<'EOF'
FILE Base.java
Base ->
FILE Document.java
Attachment ->
Base -> Attachment, Document
Document ->
Identifiable -> Document
Writable -> Document
FILE FeaturedDocument.java
Document -> FeaturedDocument
FeaturedDocument ->
FILE Identifiable.java
Identifiable ->
FILE Readable.java
Readable ->
FILE Writable.java
Readable -> Writable
Writable ->
EOF
else
    cat > "$test_dir/expected.txt" <<'EOF'
Attachment ->
Base -> Attachment, Document
Document -> FeaturedDocument
FeaturedDocument ->
Identifiable -> Document
Readable -> Writable
Writable -> Document
EOF
fi
run_lab examples/project > "$test_dir/actual.txt"
diff -u "$test_dir/expected.txt" "$test_dir/actual.txt"
check_mise() {
    timeout 60s mise run --skip-deps "lab$variant" "$@" > "$test_dir/actual.txt"
    diff -u "$test_dir/expected.txt" "$test_dir/actual.txt"
}

reject_mise() {
    if timeout 60s mise run --skip-deps "lab$variant" "$@" > "$test_dir/actual.txt" 2> "$test_dir/error.txt"; then
        echo "Неожиданный успех: lab$variant $*" >&2
        exit 1
    else
        test "$?" -ne 124
    fi
    test ! -s "$test_dir/actual.txt"
    test -s "$test_dir/error.txt"
}

check_mise --example
case "$variant" in
    3-optimized|5|6|8)
        check_mise examples/project 2
        check_mise --example --workers 2
        reject_mise --example --workers 0
        reject_mise examples/project 1 --workers 2
        ;;
esac
if [ "$lab" = 6 ]; then
    check_mise --example --capacity 1
    check_mise examples/project -w 2 -c 1
    reject_mise --example --capacity invalid
fi
if [ "$lab" = 8 ]; then
    reject_mise --example examples/project
    reject_mise --example --capacity 1
fi
if [ "$variant" = 3-optimized ]; then
    mise run --skip-deps lab3-optimized --benchmark --example --workers 2 > "$test_dir/cli-benchmark.txt"
    grep -q '^files=6 workers=2 ' "$test_dir/cli-benchmark.txt"
fi
javac -encoding UTF-8 -d "$test_dir/classes" examples/project/*.java

if [ "$lab" = 3 ]; then
    run_lab --benchmark examples/project > "$test_dir/benchmark.txt"
    awk 'NF == 3 && $1 == "files=6" && $2 ~ /^workers=[0-9]+$/ && $3 ~ /^index_ms=[0-9]+[.][0-9]+$/ {valid++} END {exit NR != 1 || valid != 1}' "$test_dir/benchmark.txt"
fi

mkdir -p "$test_dir/project/nested" "$test_dir/empty"
cat > "$test_dir/project/nested/Sample.java" <<'EOF'
package sample;
interface Readable {}
interface Writable {}
interface Both extends Readable, Writable {}
class Parent<T> {}
class Child extends sample.Parent<String> implements Both {
    String text = "class Fake extends Wrong {}";
    static class Nested extends Parent<Integer> {}
}
EOF
cat > "$test_dir/expected.txt" <<'EOF'
Both -> Child
Child ->
Nested ->
Parent -> Child, Nested
Readable -> Both
Writable -> Both
EOF
if [ "$lab" = 3 ]; then
    printf '%s\n' 'FILE nested/Sample.java' > "$test_dir/with-header.txt"
    cat "$test_dir/expected.txt" >> "$test_dir/with-header.txt"
    mv "$test_dir/with-header.txt" "$test_dir/expected.txt"
fi
run_lab "$test_dir/project" > "$test_dir/actual.txt"
diff -u "$test_dir/expected.txt" "$test_dir/actual.txt"

run_lab "$test_dir/empty" > "$test_dir/actual.txt"
test ! -s "$test_dir/actual.txt"

if run_lab "$test_dir/missing" > "$test_dir/actual.txt" 2> "$test_dir/error.txt"; then
    echo 'Отсутствующая папка должна завершать программу с ошибкой' >&2
    exit 1
fi
test ! -s "$test_dir/actual.txt"
test -s "$test_dir/error.txt"

if run_lab examples/project extra > "$test_dir/actual.txt" 2> "$test_dir/error.txt"; then
    echo 'Лишние аргументы должны завершать программу с ошибкой' >&2
    exit 1
fi
test ! -s "$test_dir/actual.txt"
test -s "$test_dir/error.txt"

if [ "$lab" != 2 ]; then
    mkdir -p "$test_dir/invalid" "$test_dir/many files"
    printf '%s\n' 'class Broken extends {' > "$test_dir/invalid/Broken.java"
    printf '%s\n' 'class Valid {}' > "$test_dir/invalid/Valid.java"
    if run_lab "$test_dir/invalid" > "$test_dir/actual.txt" 2> "$test_dir/error.txt"; then
        echo 'Ошибка синтаксиса должна завершать программу с ошибкой' >&2
        exit 1
    fi
    test ! -s "$test_dir/actual.txt"
    test -s "$test_dir/error.txt"

    : > "$test_dir/expected.txt"
    number=1
    while [ "$number" -le 80 ]; do
        name=$(printf 'Child%03d' "$number")
        printf 'class %s extends Parent implements Marker {}\n' "$name" > "$test_dir/many files/$name.java"
        if [ "$lab" = 3 ]; then
            printf 'FILE %s.java\n%s ->\nMarker -> %s\nParent -> %s\n' "$name" "$name" "$name" "$name" >> "$test_dir/expected.txt"
        else
            printf '%s ->\n' "$name" >> "$test_dir/expected.txt"
        fi
        number=$((number + 1))
    done
    if [ "$lab" != 3 ]; then
        for parent in Marker Parent; do
            printf '%s -> ' "$parent" >> "$test_dir/expected.txt"
            number=1
            while [ "$number" -le 80 ]; do
                if [ "$number" -gt 1 ]; then printf ', ' >> "$test_dir/expected.txt"; fi
                printf 'Child%03d' "$number" >> "$test_dir/expected.txt"
                number=$((number + 1))
            done
            printf '\n' >> "$test_dir/expected.txt"
        done
    fi
    if [ "$lab" -ge 7 ]; then
        mkdir "$test_dir/many files/копия #1"
        cp "$test_dir/many files/Child001.java" "$test_dir/many files/копия #1/Child001.java"
        printf 'class Parent {}\n' > "$test_dir/many files/Parent.java"
    fi
    if [ "$lab" = 8 ]; then check_mise "$test_dir/many files" --workers 2; fi
    run_lab "$test_dir/many files" > "$test_dir/actual.txt"
    diff -u "$test_dir/expected.txt" "$test_dir/actual.txt"
    if [ "$lab" = 5 ] || [ "$lab" = 6 ] || [ "$lab" = 8 ] || [ "$variant" = 3-optimized ]; then
        for workers in 1 3; do
            run_lab "$test_dir/many files" "$workers" > "$test_dir/actual.txt"
            diff -u "$test_dir/expected.txt" "$test_dir/actual.txt"
        done
        for workers in 0 -1 invalid; do
            if run_lab examples/project "$workers" > "$test_dir/actual.txt" 2> "$test_dir/error.txt"; then
                echo 'Неверное число потоков должно завершать программу с ошибкой' >&2
                exit 1
            fi
            test ! -s "$test_dir/actual.txt"
            test -s "$test_dir/error.txt"
        done
        if [ "$lab" = 6 ]; then
            set -- 2 1 extra
        else
            set -- 2 extra
        fi
        if run_lab examples/project "$@" > "$test_dir/actual.txt" 2> "$test_dir/error.txt"; then
            echo 'Лишние аргументы должны завершать программу с ошибкой' >&2
            exit 1
        fi
        test ! -s "$test_dir/actual.txt"
        test -s "$test_dir/error.txt"
    fi

    if [ "$lab" = 6 ]; then
        for workers in 1 3; do
            run_lab "$test_dir/many files" "$workers" 1 > "$test_dir/actual.txt"
            diff -u "$test_dir/expected.txt" "$test_dir/actual.txt"
        done
        run_lab "$test_dir/empty" 3 1 > "$test_dir/actual.txt"
        test ! -s "$test_dir/actual.txt"
        if run_lab "$test_dir/invalid" 3 1 > "$test_dir/actual.txt" 2> "$test_dir/error.txt"; then
            echo 'Ошибка синтаксиса с ограниченными очередями должна завершать программу с ошибкой' >&2
            exit 1
        fi
        test ! -s "$test_dir/actual.txt"
        test -s "$test_dir/error.txt"
        for capacity in 0 -1 invalid; do
            if run_lab examples/project 2 "$capacity" > "$test_dir/actual.txt" 2> "$test_dir/error.txt"; then
                echo 'Неверная ёмкость очередей должна завершать программу с ошибкой' >&2
                exit 1
            fi
            test ! -s "$test_dir/actual.txt"
            test -s "$test_dir/error.txt"
        done
    fi
fi
echo "Проверки лабораторной $variant пройдены"
