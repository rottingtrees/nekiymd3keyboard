"""Build the offline catalogue from Unicode 17 and CLDR Russian annotations."""
import json, re, sys, unicodedata
from pathlib import Path
src = Path(sys.argv[1])
out = Path("app/src/main/assets/catalog")
out.mkdir(exist_ok=True)
annotations = json.loads((src/"ru18.json").read_text())["annotations"]["annotations"]
def aliases(value):
    item = annotations.get(value.replace("\ufe0f",""), {})
    return " ".join(item.get("tts",[]) + item.get("default",[]))
groups = iter(["Лица","Люди","Компоненты","Природа","Еда","Места","Занятия","Предметы","Знаки","Флаги"])
with (out/"emoji.tsv").open("w") as f:
    for line in (src/"emoji-test.txt").read_text().splitlines():
        if line.startswith("# group:"): group = next(groups)
        if "; fully-qualified" not in line: continue
        value = "".join(chr(int(x,16)) for x in line.split(";")[0].split())
        name = line.split(" # ",1)[1].split(" ",2)[2]
        base = re.sub("[🏻-🏿]","",value)
        print(group,value,(name+" "+aliases(base)).strip(),sep="\t",file=f)
blocks = []
for line in (src/"Blocks.txt").read_text().splitlines():
    if not re.match("^[0-9A-F]+\\.\\.",line): continue
    span,name = line.split("; ")
    blocks.append((*[int(x,16) for x in span.split("..")],name))
idx = 0
count = 0
with (out/"unicode.tsv").open("w") as f:
    for line in (src/"UnicodeData.txt").read_text().splitlines():
        code,name,cat = line.split(";")[:3]
        if cat in ("Cs","Cc","Cf","Co","Zp","Zl"): continue
        cp = int(code,16)
        if name.endswith("First>"):
            first = cp
            continue
        for n in range(first if name.endswith("Last>") else cp,cp+1):
            while n>blocks[idx][1]: idx+=1
            assert n>=blocks[idx][0]
            value=chr(n)
            title=unicodedata.name(value,name[1:].split(",")[0].upper()+"-"+format(n,"X")) if name.startswith("<") else name
            print(blocks[idx][2],format(n,"04X"),(title+" "+aliases(value)).strip(),sep="\t",file=f)
            count+=1
print(count)
# Assigned spans for immediate block browsing without parsing the search index.
ranges = {}
for line in (out/"unicode.tsv").read_text().splitlines():
    name,code,_ = line.split("\t",2)
    spans = ranges.setdefault(name,[])
    n = int(code,16)
    if spans and n == spans[-1][1]+1:
        spans[-1][1] = n
    else:
        spans.append([n,n])
with (out/"blocks.tsv").open("w") as f:
    for name,spans in ranges.items():
        print(name,",".join(f"{a}-{b}" for a,b in spans),sep="\t",file=f)
