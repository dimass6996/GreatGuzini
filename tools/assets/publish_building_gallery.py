"""Publish the module gallery from Building Kit Lab framebuffer captures."""
from collections import Counter
from html import escape
import json
from pathlib import Path

from PIL import Image, ImageStat

ROOT = Path(__file__).resolve().parents[2]
KIT = ROOT / "core/src/main/resources/building"
CAPTURES = ROOT / "build/building-modules"
DEST = ROOT / "docs/building-kit"
TYPES = {
    "FOUNDATION": "Фундаменты", "WALL": "Стены", "CORNER": "Углы", "FRAME": "Рамы и коробки",
    "LEAF": "Створки", "SLAB": "Плиты перекрытий", "STAIR": "Лестницы", "ROOF": "Кровля",
    "GABLE": "Фронтоны", "COLUMN": "Колонны", "RAIL": "Перила", "TRIM": "Отделочные элементы",
}
FEATURED = (
    "wall-ext-window", "wall-ext-garage", "corner-ext", "frame-ext-panorama", "stairs-straight", "roof-gable-2-5",
    "foundation-2-1", "leaf-garage", "roof-shed-2-5", "roof-flat-3-3",
)


def number(n):
    return f"{n:g}".replace(".", ",")


def image_for(part_id):
    destination = DEST / "renders" / f"{part_id}.webp"
    with Image.open(CAPTURES / f"{part_id}.png") as source:
        image = source.convert("RGB")
        image.thumbnail((440,275),Image.Resampling.LANCZOS)
        if max(ImageStat.Stat(image).stddev) < 3:
            raise ValueError(f"Empty Lab frame for {part_id}")
        image.save(destination, "WEBP", quality=86, method=5)


def card(part):
    id_ = part["id"]
    slots = ", ".join(part["slots"])
    dims = " × ".join(number(n) for n in part["dimensions"])
    label = TYPES[part["type"]]
    image = f"renders/{id_}.webp"
    original = "../../core/src/main/resources/building/" + part["model"]
    loading = "eager" if id_ in FEATURED else "lazy"
    return f'''<article id="{id_}" data-type="{part["type"]}" data-search="{escape(" ".join((id_,label,slots)))}">
<a href="{image}"><img width="440" height="275" alt="{id_} · VILLAGE Building Kit" src="{image}" loading="{loading}"></a>
<div class="data"><h2>{id_}</h2><p>{label} · {dims} м</p>
<details><summary>Геометрия и соединения</summary>
<dl><dt>Слоты отделки</dt><dd>{escape(slots)}</dd>
<dt>Разъёмы</dt><dd>{len(part["sockets"])} · {escape(", ".join(part["compatible"]) or "декоративное сопряжение")}</dd>
<dt>Геометрия</dt><dd>{part["triangles"]:,} треуг. · v{part["version"]} · {len(part["collision"])} объёмов коллизии</dd>
<dt>Авторство</dt><dd>VILLAGE Building Kit</dd>
</dl><a href="{original}">Открыть GLB</a></details></div>
</article>'''


def main():
    (DEST/"renders").mkdir(parents=True,exist_ok=True)
    kit = json.loads((KIT/"kit.json").read_text())
    parts = {part["id"]:part for part in kit["parts"]}
    order = list(FEATURED) + [id_ for key in TYPES for id_,part in parts.items()
                              if part["type"]==key and id_ not in FEATURED]
    counts = Counter(part["type"] for part in parts.values())
    for id_ in order:
        image_for(id_)
    filters = "".join(f'<option value="{key}">{text} · {counts[key]}</option>' for key,text in TYPES.items())
    cards = "\n".join(card(parts[id_]) for id_ in order)
    (DEST/"index.html").write_text(f'''<!doctype html>
<html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>VILLAGE Building Kit — модули</title>
<style>
:root {{color-scheme:light;--text:#242a23;--dim:#4d5a50;--accent:#37583e;--line:#cbd2c8;--bg:#f4f3ec;--white:#fffefa}}
* {{box-sizing:border-box}} body {{font:15px/1.45 system-ui,sans-serif;background:var(--bg);color:var(--text);margin:0}}
main {{max-width:1450px;margin:auto;padding:36px clamp(15px,4vw,58px)}} h1 {{font-size:clamp(28px,5vw,47px);letter-spacing:-.04em;margin:0 0 7px;line-height:1.04}}
p {{margin:5px 0;color:var(--dim)}} nav {{display:flex;flex-wrap:wrap;gap:8px 23px;margin:17px 0 21px}} a {{color:var(--accent);text-underline-offset:3px}}
.filter {{display:grid;grid-template-columns:1.5fr 1fr;gap:12px;padding:12px 0;border-block:1px solid var(--line);margin:20px 0 12px}}
label {{font-weight:650}} input,select {{width:100%;margin-top:4px;padding:9px 10px;font:inherit;background:var(--white);border:1px solid var(--line);border-radius:5px;color:var(--text)}}
:focus-visible {{outline:2px solid #347653;outline-offset:3px}} .grid {{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,250px),1fr));gap:15px;align-items:start}}
article {{border:1px solid var(--line);border-radius:10px;overflow:hidden;background:var(--white);min-width:0}} article:target {{outline:3px solid #347653}}
img {{width:100%;height:auto;display:block;background:#d7dfca}} .data {{padding:12px 14px}} h2 {{font-size:17px;margin:0;overflow-wrap:anywhere}}
details {{border-top:1px solid var(--line);padding-top:8px;margin-top:8px}} summary {{cursor:pointer;color:var(--accent);font-weight:650}}
dt {{margin-top:7px;font-weight:650}} dd {{margin:0;overflow-wrap:anywhere;color:var(--dim)}} #count {{margin:10px 0 13px}}
@media(max-width:600px) {{.filter {{grid-template-columns:1fr}}}}
</style></head>
<body><main><h1>VILLAGE Building Kit</h1>
<p>Компоненты в одинаковом освещении из Building Kit Lab. Размеры в метрах даны в порядке ширина × высота × глубина.</p>
<nav aria-label="Материалы обзора">
<a href="../../BUILDING_KIT.md">Руководство и кадры домов</a>
<a href="../../BUILDING_SPEC.md">Размерный стандарт</a>
<a href="../../core/src/main/resources/building/kit.json">Каталог JSON</a>
<a href="../../game/captures/building-kit/10-kit-parts.png">Стыковка модулей в Lab</a>
</nav>
<div class="filter"><label>Поиск <input id="query" type="search" placeholder="Например, wall-ext, trim или garage"></label>
<label>Тип <select id="type"><option value="">Все типы</option>{filters}</select></label></div>
<p id="count" aria-live="polite">Модулей · {len(parts)}</p>
<div class="grid">{cards}</div></main>
<script>
const input=document.getElementById('query');
const type=document.getElementById('type');
const count=document.getElementById('count');
const cards=[...document.querySelectorAll('article')];
function filter() {{
    const terms=input.value.toLowerCase().trim().split(/\\s+/);
    let showing=0;
    for(const card of cards) {{
        const matches=terms.every(term=>card.dataset.search.toLowerCase().includes(term));
        card.hidden=!matches || type.value!=='' && card.dataset.type!==type.value;
        if(!card.hidden) showing++;
    }}
    count.textContent=showing ? 'Модулей · '+showing : 'Модули не найдены';
}}
input.addEventListener('input',filter);
type.addEventListener('change',filter);
</script></body></html>
''',encoding="utf-8")
    print(f"Published {len(order)} Building Kit Lab renders")


if __name__ == "__main__":
    main()
