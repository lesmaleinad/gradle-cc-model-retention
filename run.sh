#!/bin/bash
# Needs a JDK: jcmd is taken from JAVA_HOME, or from the PATH.
cd "$(dirname "$0")" || exit 1
JCMD=${JAVA_HOME:+$JAVA_HOME/bin/}jcmd
run() { # $1 = miss or hit
  ./gradlew :p300:holdOpen > "out_$1.log" 2>&1 &
  until pid=$(sed -n 's/^HOLD-OPEN pid=//p' "out_$1.log" 2>/dev/null); [ -n "$pid" ]; do
    kill -0 $! 2>/dev/null || { cat "out_$1.log"; exit 1; }
    sleep 1
  done
  # GC.class_histogram runs a full collection first, so it counts only reachable objects.
  "$JCMD" "$pid" GC.class_histogram > "histo_$1.txt"
  awk -v run="$1" '
    $4 == "org.gradle.api.internal.project.DefaultProject_Decorated" { projects = $2 }
    /^Total/ { bytes = $3 }
    END { printf "%-5s %d DefaultProject_Decorated instances, %d MB live\n", run ":", projects, bytes / 1000000 }' "histo_$1.txt"
  wait
}
rm -rf .gradle
echo "The build has 301 projects. Instances reachable while a task executes:"
run miss
run hit
