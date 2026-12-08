#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
build=$(mktemp -d)
trap 'rm -rf "$build"' EXIT
if command -v javac >/dev/null; then
  compiler=(javac --release 17)
else
  compiler=(java -m jdk.compiler/com.sun.tools.javac.Main -source 17 -target 17 -Xlint:-options)
fi
"${compiler[@]}" -d "$build" app/src/main/java/br/com/limalabs/jogoteca/LibraryModel.java tests/LibraryModelTest.java
java -cp "$build" br.com.limalabs.jogoteca.LibraryModelTest
