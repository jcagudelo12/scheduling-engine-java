#!/usr/bin/env bash
# Lanza UNA corrida del experimento de la tesis (lo usa la pestaña "3. Experimento" del laboratorio).
#
#   lab/run-experiment.sh <carpeta-de-la-corrida> [--analyze]
#
# La carpeta debe traer config.json; los resultados quedan en <carpeta>/out/. Se ejecuta desde la raíz del repositorio.
# Si el jar del simulador no existe o es más viejo que el código, lo compila antes (la primera vez tarda un poco).
# Imprime "LAB_JAVA_START <segundos>" justo antes de lanzar el simulador: la página lo usa para estimar el tiempo.
# No usa `exec` a propósito: el script sigue vivo mientras corre Java, y así la página sabe si la corrida continúa.
set -euo pipefail

RUN_DIR=${1:?uso: run-experiment.sh <carpeta-de-la-corrida> [--analyze]}
shift
JAR=simulation/target/sched-simulation.jar

if [ ! -f "$JAR" ] || [ -n "$(find simulation/src simulation/pom.xml domain/src solver/src pom.xml -newer "$JAR" -type f -print -quit 2>/dev/null)" ]; then
  echo "==> Compilando el simulador (primera vez o código cambiado)"
  ./mvnw -B -q package -DskipTests -pl simulation -am
fi

mkdir -p "$RUN_DIR/out"
echo "LAB_JAVA_START $(date +%s)"
java -jar "$JAR" experiment --config "$RUN_DIR/config.json" --out "$RUN_DIR/out" "$@"
