#!/usr/bin/env bash
# Requires JDK 17+, Python 3 and Kotlin 2.x on PATH. No Android SDK or network.
set -euo pipefail
cd "$(dirname "$0")/.."
temp=$(mktemp -d)
trap 'rm -rf -- "$temp"' EXIT
src=app/src/main/java/dev/neki
kotlinc "$src"/{Dictionary,Glide,Languages,SymbolLayout,Typing,RussianGrammar,RussianContext,LearnedWords,ParticlePool}.kt \
    scripts/DictionaryBench.kt -include-runtime -d "$temp/bench.jar"
python3 - <<'PYTHON' | java -Xmx768m -XX:ActiveProcessorCount=3 -jar "$temp/bench.jar"
import json
from pathlib import Path
data = json.loads(Path('app/src/main/assets/words.json').read_text(encoding='utf-8'))
for lang in ('ru', 'en'):
    print(data[lang])
PYTHON
