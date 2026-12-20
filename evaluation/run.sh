#!/bin/sh
# SPDX-License-Identifier: MIT
# Single entry point of the evaluation package of the DEC reasoner 1.0. See README.md.
#   ./run.sh --setup                          resolve the Jena 4.8.0 dependencies (needs Maven) into lib/classpath.txt; once
#   ./run.sh --estimate [options]             print the memory plan and the estimated duration, then exit
#   ./run.sh --group naive|infra|optimized|all [--sizes 2500,5000,10k] [--engines rdfs,micro,mini,full] [--configs A,B,C] [--cap 300]
#   ./run.sh --dry --group optimized          minimal dry run (size 2500, RDFS, configuration A, a few slices), results in results-dry/
#   ./run.sh --report                         rebuild results/tables.md from the raw files
# Environment: JAVA_HOME (JDK 17+; otherwise detected), DEC_JAR (default lib/dec-1.0.0.jar), TMPDIR (work files).
set -e
H=$(cd "$(dirname "$0")" && pwd)
if [ -z "$JAVA_HOME" ] && [ -x /usr/libexec/java_home ]; then
  JAVA_HOME=$(/usr/libexec/java_home 2>/dev/null || true)
fi
if [ -z "$JAVA_HOME" ]; then
  for d in /Library/Java/JavaVirtualMachines/*/Contents/Home /usr/lib/jvm/*; do
    [ -x "$d/bin/javac" ] && JAVA_HOME="$d"
  done
fi
if [ -n "$JAVA_HOME" ]; then export JAVA_HOME; else unset JAVA_HOME; fi
"${JAVA_HOME:+$JAVA_HOME/bin/}java" -version >/dev/null 2>&1 || { echo "run.sh: no Java found: set JAVA_HOME (JDK 17 or later)" >&2; exit 1; }
case "$1" in
  --setup)
    command -v mvn >/dev/null 2>&1 || { echo "run.sh: Maven (mvn) is needed once, for --setup; or write the classpath of the 1.0 in lib/classpath.txt yourself" >&2; exit 1; }
    mvn -q -f "$H/lib/pom.xml" dependency:build-classpath -Dmdep.outputFile="$H/lib/classpath.txt" -Dmdep.includeScope=runtime
    echo "wrote $H/lib/classpath.txt"
    exit 0 ;;
  --report)
    shift
    exec python3 -I "$H/scripts/measure.py" report "$@" ;;
esac
if [ ! -s "$H/lib/classpath.txt" ] && [ -z "$DEC_CLASSPATH_FILE" ]; then
  echo "run.sh: lib/classpath.txt missing: run ./run.sh --setup first" >&2
  exit 1
fi
if command -v caffeinate >/dev/null 2>&1; then
  exec caffeinate -i python3 -I "$H/scripts/measure.py" "$@"
fi
exec python3 -I "$H/scripts/measure.py" "$@"
