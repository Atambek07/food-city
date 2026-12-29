import json, sys, glob, shutil, pathlib
sys.path.insert(0, str(pathlib.Path(__file__).parent))
from assign import A
repo = pathlib.Path(sys.argv[1]); out = pathlib.Path(sys.argv[2])
keys = {c['name']['ru'] + '|' + d['name']['ru'] for f in glob.glob(str(repo / 'seed/menu/*.json'))
        for c in json.load(open(f))['categories'] for d in c['dishes']}
dst = repo / 'seed/photos'; dst.mkdir(exist_ok=True)
index = {}
for name, dishes in A.items():
    for k in dishes:
        assert k in keys, f'нет в меню: {k}'
        index[k] = name + '.webp'
    # фото прошлых партий уже лежат в seed/photos; из out копируем только новые
    if (out / (name + '.webp')).exists():
        shutil.copy(out / (name + '.webp'), dst / (name + '.webp'))
    assert (dst / (name + '.webp')).exists(), f'нет файла: {name}.webp'
json.dump(dict(sorted(index.items())), open(dst / 'index.json', 'w'), ensure_ascii=False, indent=1)
print(len(A), 'фото,', len(index), 'названий из', len(keys))
