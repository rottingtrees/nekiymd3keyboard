"""Build local predictions from Universal Dependencies r2.16 train files.
Pass a directory containing the uncompressed ru_gsd, ru_taiga and en_ewt
*-ud-train*.conllu files. See assets/predictions/LICENSE.txt for attribution.
"""
import json
import sys
from collections import Counter, defaultdict
from pathlib import Path

assets = Path(__file__).resolve().parents[1] / 'app/src/main/assets'
source = Path(sys.argv[1])
dictionary = json.loads((assets / 'words.json').read_text(encoding='utf-8'))
for lang, datasets in [('ru', ['ru_gsd', 'ru_taiga']), ('en', ['en_ewt'])]:
    known = set(dictionary[lang].split())
    counts = defaultdict(Counter)
    for dataset in datasets:
        paths = sorted(source.glob(dataset + '-ud-train*.conllu'))
        assert len(paths) == (5 if dataset == 'ru_taiga' else 1)
        for path in paths:
            previous = None
            with path.open(encoding='utf-8') as data:
                for line in data:
                    fields = line.split('\t', 4)
                    if len(fields) < 5 or not fields[0].isdigit() or fields[3] in ('PROPN', 'NUM', 'SYM'):
                        previous = None
                        continue
                    word = fields[1].lower()
                    if word not in known:
                        previous = None
                        continue
                    if previous and word != previous:
                        counts[previous][word] += 1
                    previous = word
    output = assets / 'predictions' / (lang + '.txt')
    with output.open('w', encoding='utf-8') as out:
        for word, options in sorted(counts.items()):
            top = [w for w, n in options.most_common(5) if n >= 2]
            if top:
                print(word, *top, file=out)
