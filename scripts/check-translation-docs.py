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
        print('Documented dependency:',re.findall(r'com.google.mlkit:translate:[0-9.]+',body.replace(' ','' )))
    if topic == 'translation-language-support':
        print('Supported languages:',body[:2200])

with urllib.request.urlopen('https://cloud.google.com/translate/attribution',timeout=20) as response:
    page = response.read().decode('utf-8')
    article = Article()
    article.feed(page)
    text = ' '.join(' '.join(article.body).split())
    for section in re.split(r'(?<=\.)\s+',text):
        if re.search(r'logo|brand|badge|attribut|disclaimer|translated by|powered by',section,re.I):
            print('Attribution guideline:',section[:700])
    for link in re.findall('(?:src|href)="([^"]+)"',page):
        if re.search(r'(?:logo|attribut|badge|translate).*\.(png|svg|zip)$',link,re.I):
            print('Brand asset:',link[:300])
    print("Required disclaimer:",text.partition("THIS SERVICE")[2][:450])
    from urllib.parse import urljoin
    url = urljoin(response.geturl(),'/static/translate/images/google-translate-attribution.zip')
    print("Official badge package:",url)
    with urllib.request.urlopen(url,timeout=20) as badges:
        Path('google-translate-attribution.zip').write_bytes(badges.read())
