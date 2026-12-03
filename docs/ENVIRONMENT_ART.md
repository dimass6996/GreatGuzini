# Environment Art

Художественный режим использует утверждённые высоты, русла, скальные пресеты, лес и проезды региона. Плотная мелкая растительность проверяется на трёх участках в основном мире. Палитра и свет распространяются на обозримое окружение в этом режиме, поэтому дальние планы остаются частью одной сцены.

```bash
./gradlew :lwjgl3:run --args='--scene=region --environment-art --quality=high'
./gradlew :lwjgl3:captureEnvironmentArt :lwjgl3:compareEnvironmentArt
./gradlew :lwjgl3:profileEnvironmentArt :lwjgl3:profileEnvironmentBaseline
```

`Tab` меняет камеру, `C` включает обзор с тачпада, `G` переключает полёт и уровень глаз. `V` убирает растительность и локальный природный декор для просмотра поверхностей, `F12` сохраняет кадр. `--art-baseline` использует те же камеры с предыдущими материалами, освещением и наполнением.

## Устройство

- Трава получает высоту и уклон от итоговой поверхности. Детерминированное заполнение совмещает карты плотности, биомы, два масштаба группировки, естественные просветы, посадку корней и отступы от дорог, площадок и воды. Камыш имеет отдельный профиль влажности.
- Три формы листьев используют размеры и силуэты курированных моделей Quaternius и KayKit. Плотный покров рисуется инстансами, вблизи с геометрией сложенного листа. На дистанции остаются упрощённые формы, затем рисунок лугового материала. Ветер сгибает верхушки, сохраняя основания. На Low используются дистанции 17/33/60 м, на High 26/54/84 м.
- Камни, цветы, папоротники, кусты, мох, пни и валежник размещаются небольшими группами. Для GLB проверяются измеренный радиус, опорная поверхность, препятствия и соседние экземпляры. В цикле кадра модели отсекаются по чанкам.
- Земля имеет семь визуальных поверхностей. Рисунок травы, подстилки, песка и гравия собран в одной бесшовной текстуре из стилизованных форм. Скальный материал подчёркивает геометрию, наклон и реальные тени. [Исходник текстуры](../tools/environment_detail.py)
- На воде течение меняет широкие полосы и мелкие блики. Песчаное дно просматривается у кромки, глубина темнее. Камни на кромке образуют разводы. Свет использует тёплое солнце, рассеянный свет неба, карту теней и постепенное воздушное ослабление дальних планов.

Подготовлены семь GLB из локальных библиотек. Fine meadow grass, Tall bankside grass и Water-worn pebble взяты у Quaternius. White flower group, Bluebell group, Woodland stump и Woodland moss взяты у Cenji. Кусты KayKit, валуны Quaternius, папоротники и валежник переиспользованы. [Каталог](../ASSET_CATALOG.json) · [Лицензии](../ASSET_LICENSES.md)

## Сравнение с референсами

- **Луг у западной реки.** В природном референсе узкая бирюзовая вода ведёт взгляд между плотными рощами. В VILLAGE изгиб шире. Передний план формируют низкий покров, камыш, песок и валуны, средний — вода и мост, дальний — лес, каскад и хребты. У кромки видно дно. Вода на снимке прохладнее, а дальний берег открытее, чем в референсе. [Природный регион](<../game/References/Природный регион.png>)
- **Хвойный лес у кемпинга.** В референсе тёмные кроны обрамляют золотистую тропу и яркий просвет. В игре тропа уходит за поворот между стволами, рядом видны валуны, пень, валежник и папоротники. Под пологом больше открытой земли, а просвет в конце тропы мягче по свету. [Лесная тропа](<../game/References/Вставленное изображение (4).png>)
- **Скальная терраса.** В референсе большие скальные грани светлее и более угловаты. На принятом плато склон округлее, а грани серо-синие. Нижний край близкого кадра обрамляют валун, папоротник и трава. На верхних полках покров остаётся разреженным. [Скальная долина](<../game/References/Вставленное изображение (2).png>)

Чистые заливки и мягкие переходы света сопоставлялись со стилистикой [Gamble With Your Friends](https://store.steampowered.com/app/3892270/Gamble_With_Your_Friends/).

## Игровые кадры

| Участок | Уровень глаз | Небольшая высота | Издалека |
| --- | --- | --- | --- |
| Речной луг | [После](../game/captures/environment-art/high/region-meadow-eye.png) · [До](../game/captures/environment-art/before-high/region-meadow-eye.png) | [После](../game/captures/environment-art/high/region-meadow-rise.png) · [До](../game/captures/environment-art/before-high/region-meadow-rise.png) | [После](../game/captures/environment-art/high/region-meadow-distance.png) · [До](../game/captures/environment-art/before-high/region-meadow-distance.png) |
| Хвойный лес | [После](../game/captures/environment-art/high/region-forest-eye.png) · [До](../game/captures/environment-art/before-high/region-forest-eye.png) | [После](../game/captures/environment-art/high/region-forest-rise.png) · [До](../game/captures/environment-art/before-high/region-forest-rise.png) | [После](../game/captures/environment-art/high/region-forest-distance.png) · [До](../game/captures/environment-art/before-high/region-forest-distance.png) |
| Скальная терраса | [После](../game/captures/environment-art/high/region-terrace-eye.png) · [До](../game/captures/environment-art/before-high/region-terrace-eye.png) | [После](../game/captures/environment-art/high/region-terrace-rise.png) · [До](../game/captures/environment-art/before-high/region-terrace-rise.png) | [После](../game/captures/environment-art/high/region-terrace-distance.png) · [До](../game/captures/environment-art/before-high/region-terrace-distance.png) |

## Проверки

`auditLandscape` подтвердил исходные центры 19 площадок и просвет на 1 364 сечениях русел. По контрольным точкам GLB максимальный зазор после посадки составил 0,038 м на лугу, 0,037 м в лесу и 0,042 м на террасе. Часть кандидатов отклонена по опоре. [Показатели производительности](../PERFORMANCE.md#environment-art)
