"""Publish matched Building Art Lab captures for side-by-side review."""
from html import escape
from pathlib import Path
from PIL import Image

ROOT=Path(__file__).resolve().parents[2]
CAPTURES=ROOT/"game/captures/building-art"
OUT=ROOT/"docs/building-art"
PRESETS=(("soft","Soft Stylized"),("chunky","Chunky Cozy"),("cartoon","Cartoon"))
VIEWS=(("estate","Общий фасад"),("roof","Скаты и фронтон"),("veranda","Веранда"),
       ("window","Оконный проём"),("entry","Входная дверь"),("interior","Интерьер"))


def card(id_,label):
    path=OUT/"renders"/(id_+".webp")
    path.parent.mkdir(parents=True,exist_ok=True)
    with Image.open(CAPTURES/(id_+".png")) as source:
        image=source.convert("RGB")
        image.thumbnail((600,338),Image.Resampling.LANCZOS)
        image.save(path,"WEBP",quality=89,method=5)
    return (f'<figure><a href="../../game/captures/building-art/{id_}.png">'
            f'<img src="renders/{id_}.webp" width="600" height="338" alt="{escape(label)}"></a>'
            f'<figcaption>{escape(label)}</figcaption></figure>')


def main():
    rows=[]
    for view,title in VIEWS:
        figures="".join(card(f"{preset}-{view}",label) for preset,label in PRESETS)
        rows.append(f'<section><h2>{title}</h2><div class="triplet">{figures}</div></section>')
    additional=(
        ("chunky-cottage","Кирпичный коттедж"),("chunky-garage","Открытый гараж"),
        ("chunky-cottage-interior","Интерьер коттеджа"),("chunky-ribbon","Чёрный дом"),
        ("chunky-ribbon-interior","Панорамные окна"),("chunky-window-light","Свет у окна"),
    )
    houses="".join(card(*item) for item in additional)
    lights=(card("chunky-interior-direct","Прямой свет и общий рассеянный свет")+
            card("chunky-interior","Добавлены контактное затенение и свет от окон"))
    (OUT/"index.html").write_text(f'''<!doctype html>
<html lang="ru"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>VILLAGE Building Art</title><style>
*{{box-sizing:border-box}} body{{margin:0;background:#f4efe4;color:#283429;font:16px/1.45 system-ui,sans-serif}}
main{{max-width:1530px;margin:auto;padding:35px clamp(15px,4vw,60px)}} h1{{margin:0;line-height:1.04;font-size:clamp(34px,6vw,57px);letter-spacing:-.043em}} p{{margin:8px 0;color:#465247}}
nav{{display:flex;gap:14px;flex-wrap:wrap;margin:15px 0 25px}} a{{color:#305d44;text-underline-offset:3px}}
section{{margin-top:24px;padding-top:14px;border-top:1px solid #c9cbbb}} h2{{font-size:23px;margin:0 0 10px}}
.triplet,.pair{{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:13px}} .pair{{grid-template-columns:repeat(2,minmax(0,1fr))}}
figure{{margin:0;background:#fffdf6;border:1px solid #ccd0c4;border-radius:9px;overflow:hidden}}
figure a{{display:block}} img{{width:100%;height:auto;display:block}} figcaption{{padding:8px 11px;font-size:15px}}
a:focus-visible{{outline:3px solid #346746;outline-offset:3px}}
@media(max-width:680px){{.triplet,.pair{{grid-template-columns:1fr}}}}
</style></head>
<body><main><h1>VILLAGE Building Art</h1>
<p>Одна усадьба, те же камеры и освещение. Нажмите на кадр, чтобы открыть оригинал из игры.</p>
<nav><a href="../../BUILDING_ART.md">Критерии и запуск</a><a href="../../BUILDING_SPEC.md">Размеры и стыки</a></nav>
{''.join(rows)}
<section><h2>Chunky Cozy в трёх домах</h2><div class="triplet">{houses}</div></section>
<section><h2>Освещение интерьера</h2><div class="pair">{lights}</div></section>
</main></body></html>''',encoding="utf-8")


if __name__=="__main__":
    main()
