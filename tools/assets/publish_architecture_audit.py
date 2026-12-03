#!/usr/bin/env python3
"""Publish local audit evidence produced by Blender and the libGDX smoke test."""
from collections import Counter
import gzip
from html import escape
import json
from pathlib import Path
import re

from PIL import Image

from pipeline import ROOT, write_json

WORK = ROOT / "build/architecture-audit"
DEST = ROOT / "docs/architecture-assets"
CATEGORIES = ("Конструктор", "Окна и двери", "Фасад и кровля", "Участок",
              "Готовые постройки", "Отделка и интерьер", "Смежные модели")


def rows(path):
    return [json.loads(line) for line in path.read_text().splitlines()]


def read_runtime(path):
    return {parts[0]: dict(status=parts[1], mesh_parts=int(parts[2]), note=parts[3])
            for line in path.read_text().splitlines() if (parts := line.split("\t", 3))}


def category(asset):
    id_ = int(asset["id"][1:])
    name = asset["name"].casefold()
    if name.startswith(("building-", "low-detail-building", "suburban-house", "industrial-building")):
        return CATEGORIES[4]
    if id_ in (1, 2, 3, 6, 8, 9):
        return CATEGORIES[4]
    if name.startswith(("door", "wallwindow", "wall_window", "wall_orderwindow")):
        return CATEGORIES[1]
    if name.startswith(("wall", "stairs", "floor_kitchen", "floorfull", "floorhalf", "floorcorner", "pillar")):
        return CATEGORIES[0]
    if re.match(r"chimney|solar-panel|detail-(awning|overhang)|paneling", name) or name in {"lampwall", "lampsquareceiling"}:
        return CATEGORIES[2]
    if re.search(r"path|fence|parasol|bench|well|campfire|stonering|shrine|lantern|bridge|planter|driveway|signpost|directionsign|gravelpatch|sandyground|silo|windmill|tower", name):
        return CATEGORIES[3] if not name.startswith("cliff") else CATEGORIES[6]
    if re.match(r"cliff|hero|plant_|tree_|woodland|kaykit-woodland|rock_13|food_ingredient", name):
        return CATEGORIES[6]
    if id_ in (1026, 1028):
        return CATEGORIES[6]
    return CATEGORIES[5]


def verdict(asset, family):
    source, name = asset["source_name"], asset["name"].lower()
    if asset["id"] in {"a1026", "a1028"}:
        return "Персонаж. Исключён из архитектурного отбора по рендеру."
    if source.startswith("Legacy"):
        return "Запечённый фотореалистичный вид и высокая детализация. Исключён из набора."
    if family == CATEGORIES[6]:
        return "Смежный результат поиска. Геометрия не образует архитектурного модуля."
    if "City Kit" in source:
        if "skyscraper" in name:
            return "Городской масштаб. Силуэт не подходит деревне."
        if family == CATEGORIES[4]:
            return "Упрощённая оболочка с условным масштабом. Годится для изучения силуэта и отдельных деталей."
        return "Чистая low-poly геометрия. Требуются проверка масштаба и адаптация цвета."
    if source.startswith("Drive"):
        if family == CATEGORIES[1]:
            return "Отдельные детали читаются хорошо. Нужны нормализация размера и проверка прав."
        return "Выразительная сельская форма. Американская стилистика и неподтверждённые права ограничивают использование."
    if "Kenney" in source:
        return "Хорошая основа для мягкого интерьера. Нужны единый масштаб и согласование оттенков."
    if "KayKit" in source:
        return "Совместимые мягкие формы. Ресторанные модули требуют адаптации размеров и палитры."
    return "Совместим с природным окружением. Проверить посадку и масштаб конкретного элемента."


def diagnostics(asset):
    volumes = asset["objects"]
    members = [obj for obj in volumes if obj["triangles"] > 0]
    islands = sum(obj["islands"]["count"] for obj in members if obj["islands"] is not None)
    if len(members) > 1:
        geometry = f"{len(members)} меш-узлов. Объекты можно выделять отдельно, пригодность проверяется по семантике детали."
    elif islands > 1:
        geometry = f"{islands} связных частей после сведения совпадающих вершин. Части можно выделить по связности, швы и закрытие срезов требуют проверки."
    else:
        geometry = "Связный меш. Семантические части потребуется отобрать по граням или по слотам."
    used = Counter(name for obj in members for name, amount in obj["materials"].items() if amount > 0)
    mapped = any(material["images"] for material in asset["materials"])
    if mapped:
        color = "Умножение базового цвета меняет весь слот. Для отдельных окрашенных зон атласа нужны отдельные грани, маска или новая UV-развёртка."
    elif len(used) > 1:
        color = "Раздельно меняются фактически используемые слоты. Для частей одного цвета нужно клонировать слот или материал узла."
    elif members and any(obj["vertex_colors"] for obj in members):
        color = "Проверьте влияние вершинного цвета. Для независимых зон нужны раздельные маски или слоты."
    else:
        color = "Перекраска целого слота доступна. Подзоны требуют назначения материалов или маски."
    return geometry, color


def webp(source, target):
    with Image.open(source) as image:
        image.save(target, "WEBP", quality=86, method=5)


def html_page(assets):
    e = escape
    sources = sorted({asset["source_name"] for asset in assets})
    options = lambda values: "".join(f'<option>{e(value)}</option>' for value in values)
    cards = []
    for asset in sorted(assets, key=lambda a: (CATEGORIES.index(a["category"]), a["source_name"], a["name"])):
        id_, name, source, family = (asset[key] for key in ("id", "name", "source_name", "category"))
        sizes = " × ".join(format(x, ".4g") for x in asset["bounds"]["size"])
        unit = "ед. Blender" if asset["format"] == "blend" and asset["unit_system"] == "NONE" else "м при импорте"
        materials = ", ".join(sorted({name for obj in asset["objects"] for name, count in obj["materials"].items() if count}))
        context = " ".join((name, source, family, id_, materials, asset["style"], asset["path"]))
        status = "GLB переупакован" if asset["runtime"]["mode"] == "repacked" else (
            "Проверен после экспорта GLB" if asset["runtime"]["mode"] == "converted" else "Проверен исходный glTF/GLB")
        cards.append(f'''<article id="{id_}" data-category="{e(family)}" data-source="{e(source)}" data-search="{e(context)}">
<a href="renders/{id_}.webp"><img src="renders/{id_}.webp" width="420" height="292" loading="lazy" alt="{e(name)} · {e(source)}"></a>
<div class="info"><h2>{e(name)}</h2><p>{e(source)}</p>
<p>{e(family)} · {asset["triangles"]:,} треуг. · {e(sizes)} {unit}</p>
<details><summary>Материалы и структура</summary>
<dl><dt>Файл · {id_} · {asset["format"].upper()}</dt><dd><code>{e(asset["path"])}</code></dd>
<dt>Слоты граней</dt><dd>{e(materials or "Не назначены")}</dd><dt>Изображения</dt><dd>{e(", ".join(asset["image_names"]) or "Нет")}</dd>
<dt>Редактирование</dt><dd>{e(asset["color"])}</dd><dt>Геометрия</dt><dd>{e(asset["separation"])}</dd>
<dt>Cozy</dt><dd>{e(asset["style"])}</dd><dt>libGDX</dt><dd>{status}</dd>
<dt>Лицензия</dt><dd>{e(asset["license"] or "Не подтверждена")}</dd></dl></details></div></article>''')
    return f'''<!doctype html>
<html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>VILLAGE | Архитектурные ассеты</title>
<style>
:root {{color-scheme:light;--text:#202922;--dim:#46544b;--green:#204e3a;--line:#cbd2c8;--paper:#f4f3ed;--card:#fffefa}}
* {{box-sizing:border-box}} body {{font:15px/1.5 system-ui,sans-serif;background:var(--paper);color:var(--text);margin:0}}
main {{max-width:1460px;margin:auto;padding:38px clamp(16px,4vw,60px)}} h1 {{font-size:clamp(28px,5vw,47px);letter-spacing:-.04em;margin:0 0 8px;line-height:1.04}}
p {{margin:4px 0;color:var(--dim)}} nav {{display:flex;flex-wrap:wrap;gap:8px 22px;margin:18px 0}} a {{color:var(--green);text-underline-offset:3px}}
.filters {{display:grid;grid-template-columns:1.4fr 1fr 1.4fr;gap:12px;padding:13px 0;border-block:1px solid var(--line);margin:22px 0 12px}}
label {{font-weight:650}} input,select {{width:100%;margin-top:4px;padding:9px 10px;font:inherit;background:var(--card);border:1px solid var(--line);border-radius:5px;color:var(--text)}}
:focus-visible {{outline:2px solid #347653;outline-offset:2px}} .grid {{display:grid;grid-template-columns:repeat(auto-fill,minmax(min(100%,264px),1fr));gap:14px;align-items:start}}
article {{border:1px solid var(--line);border-radius:10px;overflow:hidden;background:var(--card);min-width:0}} article:target {{outline:3px solid #347653}}
img {{width:100%;height:auto;display:block;background:#777}} .info {{padding:12px 14px}} h2 {{font-size:17px;margin:0;overflow-wrap:anywhere}}
details {{border-top:1px solid var(--line);padding-top:8px;margin-top:8px}} summary {{cursor:pointer;color:var(--green);font-weight:650}}
dt {{margin-top:8px;font-weight:650}} dd {{margin:0;overflow-wrap:anywhere;color:var(--dim)}} .count {{margin:8px 0 15px}}
@media(max-width:730px) {{.filters {{grid-template-columns:1fr}}}}
</style></head><body><main>
<header><h1>Архитектурные ассеты VILLAGE</h1>
<p>Рендеры исходных моделей в Blender. Размеры даны в порядке ширина × глубина × высота.</p>
<nav aria-label="Материалы аудита"><a href="../../ARCHITECTURE_ASSET_AUDIT.md">Отчёт</a><a href="catalog.json">Каталог JSON</a><a href="library-files.json">Полная опись</a><a href="probes.json">Замеры проёмов</a></nav></header>
<div class="filters"><label>Поиск <input id="query" type="search" placeholder="Например, wallWindow или a1015"></label>
<label>Категория <select id="category"><option value="">Все категории</option>{options(CATEGORIES)}</select></label>
<label>Набор <select id="source"><option value="">Все наборы</option>{options(sources)}</select></label></div>
<p class="count" id="count" aria-live="polite">Моделей · {len(cards)}</p>
<div class="grid">{''.join(cards)}</div>
</main><script>
const query = document.getElementById('query');
const category = document.getElementById('category');
const source = document.getElementById('source');
const cardList = [...document.querySelectorAll('article')];
function filter() {{
    const terms = query.value.toLocaleLowerCase().trim().split(/\\s+/);
    let count = 0;
    for (const card of cardList) {{
        const matches = terms.every(term => card.dataset.search.toLocaleLowerCase().includes(term));
        card.hidden = !matches || (category.value !== '' && category.value !== card.dataset.category)
            || (source.value !== '' && source.value !== card.dataset.source);
        if (!card.hidden) count++;
    }}
    document.getElementById('count').textContent = count ? 'Моделей · ' + count : 'Модели не найдены';
}}
for (const control of [query, category, source]) control.addEventListener('input', filter);
</script></body></html>'''


def main():
    manifest = json.loads((WORK / "manifest.json").read_text())
    manifest.pop("root")
    geometry = {item["id"]: item for name in ("measurements.jsonl", "extra/inspect-0.jsonl") for item in rows(WORK / name)}
    initial = read_runtime(WORK / "runtime/direct-results.tsv")
    rerun = read_runtime(WORK / "runtime/results.tsv")
    inputs = {item["id"]: item for scope in ("runtime", "extra", "repacked") for item in rows(WORK / scope / "export-0.jsonl")}
    prepared = json.loads((ROOT / "ASSET_CATALOG.json").read_text())["assets"]
    parents = {item["model"]: item["source"] for item in prepared}
    parents.update({lod["model"]: item["source"] for item in prepared for lod in item["lods"]})
    probes = json.loads((WORK / "probes/probes.json").read_text())
    sources = {item["id"]: item for item in manifest["sources"]}
    assets = []
    rend = DEST / "renders"
    rend.mkdir(parents=True, exist_ok=True)
    for job in manifest["jobs"]:
        if not job["candidate"]:
            continue
        id_ = job["id"]
        asset = dict(geometry[id_])
        if "error" in asset:
            raise ValueError(f"Geometry verification failed for {id_}")
        parent = parents.get(asset["path"], {})
        origin = sources[asset["source"]]
        asset["license"] = parent.get("license", asset["license"])
        if parent:
            asset["source_name"] += " · " + parent["name"]
        asset["license_notice"] = parent.get("notice", origin["license_path"])
        asset["source_url"] = parent.get("url", origin.get("url"))
        asset["format"] = Path(asset["path"]).suffix[1:].lower()
        asset["category"] = category(asset)
        asset["style"] = verdict(asset, asset["category"])
        asset["image_names"] = sorted({image["name"] for mat in asset["materials"] for image in mat["images"]})
        asset["separation"], asset["color"] = diagnostics(asset)
        asset["runtime"] = dict(rerun.get(id_, initial.get(id_)))
        if asset["runtime"]["status"] != "drawn":
            raise ValueError(f"Runtime verification failed for {id_}")
        asset["runtime"]["mode"] = ("repacked" if id_ in initial and initial[id_]["status"] != "drawn"
                                    else "converted" if inputs[id_]["converted"] else "original")
        if asset["runtime"]["mode"] == "repacked":
            asset["runtime"]["original_glb"] = initial[id_]["note"]
        asset["render"] = f"renders/{id_}.webp"
        img = WORK / "previews" / f"{id_}.png"
        webp(img if img.exists() else WORK / "extra" / img.name, rend / f"{id_}.webp")
        assets.append(asset)
    for entry in probes["separation"].values():
        filename = entry["image"]
        entry["render"] = f"renders/{Path(filename).stem}.webp"
        webp(WORK / "probes" / filename, DEST / entry["render"])
        del entry["image"]
    write_json(DEST / "probes.json", probes)
    write_json(DEST / "catalog.json", {"units": "Blender X width / Y depth / Z height after import", "measured": len(geometry),
                                      "engine": "libGDX 1.13.1 · gdx-gltf 2.2.1 · Intel RPL-P", "assets": assets})
    (DEST / "library-files.json").write_text(json.dumps(manifest, separators=(",", ":"), ensure_ascii=False) + "\n")
    with gzip.open(DEST / "geometry-all.jsonl.gz", "wt", encoding="utf-8") as file:
        for record in geometry.values():
            file.write(json.dumps(record, separators=(",", ":"), ensure_ascii=False) + "\n")
    (DEST / "index.html").write_text(html_page(assets) + "\n", encoding="utf-8")
    print(f"{len(assets)} renders | {len(geometry)} measured | {Counter(asset['runtime']['mode'] for asset in assets)}")


if __name__ == "__main__":
    main()
