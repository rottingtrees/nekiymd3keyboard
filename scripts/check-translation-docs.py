"""Check the ML Kit links in README during translator-specific CI runs."""
from html.parser import HTMLParser
from pathlib import Path
import re
import urllib.request


class Article(HTMLParser):
    inside = False
    def __init__(self):
        super().__init__()
        self.body = []
    def handle_starttag(self, tag, attrs):
        if tag == 'article':
            self.inside = True
    def handle_data(self, data):
        if self.inside:
            self.body.append(data)
    def handle_endtag(self, tag):
        if tag == 'article':
            self.inside = False


readme = Path('README.md').read_text()
for topic in ['android', 'translation-language-support', 'translation-terms']:
    url = 'https://developers.google.com/ml-kit/language/translation/' + topic
    assert url in readme
    with urllib.request.urlopen(url, timeout=15) as response:
        article = Article()
        article.feed(response.read().decode('utf-8'))
    body = ' '.join(' '.join(article.body).split())
    print(topic, 'article length', len(body))
    if topic == 'translation-terms':
        # Review any changes to the attribution policy alongside the UI.
        print('Translation terms:',body[:3200])
    if topic == 'android':
        print('Documented dependency:',re.findall(r'com.google.mlkit:translate:[0-9.]+',body))
