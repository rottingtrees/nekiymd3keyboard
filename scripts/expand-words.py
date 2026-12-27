"""Run with the wordfreq 3.1.1 wheel path and Python msgpack installed."""
import gzip
import json
import re
import sys
import zipfile
from pathlib import Path

import msgpack

path = Path(__file__).resolve().parents[1] / 'app/src/main/assets/words.json'
data = json.loads(path.read_text(encoding='utf-8'))
# Retain the existing ranks. Extend families only with attested forms.
endings = {
    'ru': 'аться иться еться лось лись лась лся ются ется ится ать ить еть али ила или ило ала ал ил ого ему ому ыми ими ый ой ая ое ие ые ий их ых ами ями ом ем ам ям ах ях ов ев ей у ю а е и я ы о',
    'en': 'ing ers er ies es ed ly s y e',
}
extra = {
    'ru': 'клавиатуру клавиатурой клавиатуре клавиатуры появилось загрузилось обновилось отобразилось автозамена автоисправление автопробел свайп свайпом скриншот скриншоты',
    'en': 'autocorrect autocorrection screenshot screenshots swiping swiped keyboards',
}
with zipfile.ZipFile(sys.argv[1]) as wheel:
    for lang, suffixes in endings.items():
        words = dict.fromkeys(data[lang].split()[:50000])
        words.update(dict.fromkeys(extra[lang].split()))
        suffix = re.compile('(' + suffixes.replace(' ', '|') + ')$')
        stems = {suffix.sub('', w) for w in words}
        pattern = re.compile('[а-яё]{6,32}' if lang == 'ru' else '[a-z]{6,32}')
        raw = wheel.read(f'wordfreq/data/large_{lang}.msgpack.gz')
        for bucket in msgpack.unpackb(gzip.decompress(raw))[1:]:
            for word in bucket:
                if word in words or not pattern.fullmatch(word):
                    continue
                stem = suffix.sub('', word)
                if len(stem) >= 4 and stem != word and stem in stems:
                    words[word] = None
            if len(words) >= 60000:
                break
        assert len(words) >= 60000
        data[lang] = ' '.join(list(words)[:60000])
data['changes'] = ('50000 common alphabetic words per language plus 10000 related forms and keyboard terms, without counts. '
                   'Adapted data under CC BY-SA 4.0 https://creativecommons.org/licenses/by-sa/4.0/')
path.write_text(json.dumps(data, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
