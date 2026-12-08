#!/bin/bash
GRADLE=${1:?usage: ./run.sh /path/to/gradle-9.7.1/bin/gradle /path/to/jdk/bin/jcmd}
JCMD=${2:?usage: ./run.sh /path/to/gradle-9.7.1/bin/gradle /path/to/jdk/bin/jcmd}
run() { # $1 = miss or hit
  "$GRADLE" :p300:holdOpen > "out_$1.log" 2>&1 &
  until pid=$(sed -n 's/^HOLD-OPEN pid=//p' "out_$1.log" 2>/dev/null); [ -n "$pid" ]; do
    kill -0 $! 2>/dev/null || { cat "out_$1.log"; exit 1; }
    sleep 1
  done
  # GC.class_histogram runs a full collection first, so it counts only reachable objects.
  "$JCMD" "$pid" GC.class_histogram > "histo_$1.txt"
  awk -v run="$1" '
    $4 == "org.gradle.api.internal.project.DefaultProject_Decorated" { projects = $2 }
    /^Total/ { bytes = $3 }
    END { print run ": " projects + 0 " DefaultProject_Decorated, " bytes " live bytes" }' "histo_$1.txt"
  wait
}
rm -rf .gradle
run miss
run hit
