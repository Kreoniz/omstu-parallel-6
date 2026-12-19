#!/bin/sh
set -eu

fail() {
    printf '%s\n' "$1" >&2
    exit 2
}

positive_integer() {
    case "$2" in
        ''|*[!0-9]*) fail "$1 — укажи положительное целое число" ;;
    esac
    [ "$2" -gt 0 ] && [ "$2" -le 2147483647 ] || fail "$1 — допустимы значения от 1 до 2147483647"
}

if [ -n "${usage_count+x}" ] && [ -n "${usage_workers+x}" ]; then
    fail 'Число исполнителей задано дважды. Оставь только --workers N.'
fi
if [ -n "${usage_size+x}" ] && [ -n "${usage_capacity+x}" ]; then
    fail 'Ёмкость очередей задана дважды. Оставь только --capacity N.'
fi
workers=${usage_workers-${usage_count-}}
capacity=${usage_capacity-${usage_size-}}
if [ -n "${usage_workers+x}${usage_count+x}" ]; then positive_integer --workers "$workers"; fi
if [ -n "${usage_capacity+x}${usage_size+x}" ]; then positive_integer --capacity "$capacity"; fi

if [ "$1" = spring ]; then
    lab=${usage_lab:-2}
    case "$lab" in
        2|3|4|5|6|7|8|9) ;;
        *) fail 'Номер лабораторной должен быть от 2 до 9' ;;
    esac
    set -- "lab$lab"
    if [ -n "$workers" ]; then set -- "$@" --workers "$workers"; fi
    if [ -n "$capacity" ]; then set -- "$@" --capacity "$capacity"; fi
    unset usage_workers usage_capacity usage_count usage_size
    exec mise run "$@"
fi

if [ "${usage_example:-}" = true ]; then
    [ -z "${usage_project+x}" ] || fail 'Выбери либо --example, либо путь к проекту.'
    project=examples/project
elif [ -n "${usage_project+x}" ]; then
    project=$usage_project
    case "$project" in
        -*) fail "Неизвестный параметр $project. См. --help." ;;
    esac
    [ -d "$project" ] || fail "Нет папки проекта: $project"
else
    project=build/spring-framework
    if [ ! -d "$project" ]; then
        mkdir -p build
        git clone --depth 1 --branch v7.0.9 https://github.com/spring-projects/spring-framework.git "$project"
    fi
fi

if [ "$1" = bench ]; then
    set -- "$project"
    if [ -n "$workers" ]; then set -- "$@" "$workers"; fi
    for attempt in 1 2 3; do
        printf 'original '
        java -cp build/lab3 lab3.Main --benchmark "$project"
        printf 'optimized '
        java -cp build/lab3-optimized lab3.MainOptimized --benchmark "$@"
    done
    exit
fi

if [ "${usage_benchmark:-}" = true ]; then set -- "$@" --benchmark; fi
set -- "$@" "$project"
if [ -n "$workers" ]; then set -- "$@" "$workers"; fi
if [ -n "$capacity" ]; then
    if [ -z "$workers" ]; then set -- "$@" --capacity; fi
    set -- "$@" "$capacity"
fi
exec "$@"
