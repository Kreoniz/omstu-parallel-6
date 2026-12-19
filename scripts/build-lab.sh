#!/bin/sh
set -eu
case "$1" in
    2|3|4|5|6) source="src/lab$1/Main.java" ;;
    3-optimized) source=src/lab3/Main-optimized.java ;;
    *) exit 2 ;;
esac
out="build/lab$1"
rm -rf "$out"
mkdir -p "$out"
exec javac -encoding UTF-8 -Xlint:all -d "$out" src/common/InheritanceIndex.java "$source"
