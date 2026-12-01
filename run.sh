#!/usr/bin/env bash
# Build and run. Usage:
#   ./run.sh                 interactive menu
#   ./run.sh test            automated tests
#   ./run.sh scenarios       the three official scenarios (each from a fresh load)
#   ./run.sh bench [which]   benchmarks (ALL|HASH|BST|SORT|MATRIX)
#   ./run.sh batch <file>    any command file
set -e
cd "$(dirname "$0")"
mkdir -p out
javac -d out src/airport/*.java
case "$1" in
  test) java -cp out airport.Main --test ;;
  scenarios) for f in scenarios/scenario_*.txt; do echo "################ $f"; java -cp out airport.Main --batch "$f"; done ;;
  bench) java -cp out airport.Main --bench "${2:-ALL}" ;;
  batch) java -cp out airport.Main --batch "$2" ;;
  *) java -cp out airport.Main ;;
esac
