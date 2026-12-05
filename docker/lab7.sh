#!/bin/sh
set -eu

if [ "$#" -eq 0 ]; then
    mkdir -p /project
    tar -xf - -C /project
    set -- /project
fi

exec /opt/java/bin/java -cp '/app/parallel-labs.jar:/app/dependency/*' lab7.Main "$@"
