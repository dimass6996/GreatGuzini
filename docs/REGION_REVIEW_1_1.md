# VILLAGE · Region Review 1.1

Габариты 2 920 × 2 720 м, центры 11 владений, предприятий и дорожные связи сохранены. Отметки, размеры площадок и длины дорог приведены в [проектных размерах](REGION_METRICS.md). По шоссе длиной 3 179 м при 60 км/ч поездка заняла бы 3 мин 11 с. Подъём до ответвления к R7 длиной около 1,5 км при 30 км/ч занял бы около 3 мин. Это оценки по длинам осей и заданным скоростям.

## Лес и масштаб

В контрольной сцене 150 × 150 м размещено 638 деревьев. Молодые достигают 3,4–8,0 м, взрослые хвойные 20,1–37,3 м. Модельная оценка проекции крон на центральной площадке составляет 83,7%. Она рассчитана по объединению дисков, приближающих максимальную ширину каждой кроны.

| Вид | Кадр |
| --- | --- |
| Внутри ельника | [До исправления](../game/captures/region-rev11/diagnostics/forest-incorrect-lod.png) · [После на High](../game/captures/region-rev11/kaykit-high/region-forest-study-interior.png) · [High, 1440p](../game/captures/region-rev11/kaykit-high/1440p/region-forest-study-interior.png) |
| Вверх на полог крон | [High](../game/captures/region-rev11/kaykit-high/region-forest-study-canopy.png) |
| Массив с высоты | [High](../game/captures/region-rev11/kaykit-high/region-forest-study-aerial.png) |
| От леса к лугу | [High](../game/captures/region-rev11/kaykit-high/region-forest-study-edge.png) |
| Деревья рядом с двухэтажным домом | [High](../game/captures/region-rev11/kaykit-high/region-forest-study-scale.png) |

На кадре масштаба слева направо стоят манекен 1,77 м, автомобиль длиной 3,84 м, дом высотой 8,5 м, молодая ель 6 м, взрослая ель 26 м и крупное хвойное дерево 35 м. Для контрольного ельника выбраны `Tree_4_A_Color1`, `Tree_4_B_Color1` и `Tree_4_C_Color1` из KayKit Forest Nature Pack. Все 14 моделей с листвой и их LOD сняты в [галерее](../game/captures/region-rev11/kaykit-gallery).

В регионе размещено 60 839 деревьев. Ельники содержат 21 841 экземпляр, смешанные леса 17 814, сосновые боры 15 680, горные леса 4 356, берёзовые рощи 725, прибрежные посадки 423. Взрослые хвойные во всех биомах достигают 12,1–37,5 м, берёзы 12,0–24,9 м, лиственные 12,0–25,0 м. [Параметры размещения](../core/src/main/resources/region/forest.json)

## География

| Вид | Кадр |
| --- | --- |
| Дорога в хвойном лесу | [Лесной подъём](../game/captures/region-rev11/region-low/region-forest-road.png) |
| Подъезд у скальной террасы | [Участок дороги](../game/captures/region-rev11/region-low/region-cliff-road.png) |
| Дно Каменного каньона | [Вид с берега](../game/captures/region-rev11/region-low/region-canyon-floor.png) |
| Серебряный каскад, сбросы 43 и 37 м | [Вид из нижней чаши](../game/captures/region-rev11/region-low/region-cascade-step.png) |
| Скальная усадьба R6 | [Подход к террасе](../game/captures/region-rev11/region-low/region-estate-terrace.png) |
| Усадьба R9 на поляне | [С уровня глаз](../game/captures/region-rev11/region-low/region-estate-clearing.png) |
| Панорама вниз с плато | [Долина](../game/captures/region-rev11/region-low/region-plateau-valley.png) |
| Западная река с уровня глаз | [Берег](../game/captures/region-rev11/region-low/region-river-eye.png) |
| Весь регион | [План сверху](../game/captures/region-rev11/region-low/region-plan.png) · [Общий вид](../game/captures/region-rev11/region-low/region-valley-overview.png) |

[Все 29 контрольных видов и три маршрута](../game/captures/region-rev11/region-low) · [Прежние кадры 1.0](../game/captures/region)

[Плотность деревьев](../game/captures/region-rev11/maps/density.png) · [Лесные биомы](../game/captures/region-rev11/maps/forest-biomes.png) · [Высоты рельефа](../game/captures/region-rev11/maps/elevation.png) · [Композиции](../game/captures/region-rev11/maps/compositions.png)

В каньоне и на части прибрежных маршрутов ещё видны плавные переходы географии и крупные плоскости временных материалов. Каскад уже имеет две отдельные ступени и чашу. Выразительность примыканий скал, освещения подлеска и видов с уровня глаз остаётся предметом просмотра. [Замеры Intel UHD](../PERFORMANCE.md#region-review-11)

## Запуск

```bash
./gradlew :lwjgl3:run --args='--scene=region --forest-study --quality=high'
./gradlew :lwjgl3:run --args='--scene=region --quality=high'
./gradlew :lwjgl3:captureRegion :lwjgl3:verifyRegionRoutes :lwjgl3:captureForestStudy
./gradlew :core:auditForest --args='region build/region-map-data'
python3 tools/region/review_maps.py build/region-map-data game/captures/region-rev11/maps
```

`Tab` меняет камеру, `G` переключает высоту глаз, `M` открывает карту. Для отдельного ракурса добавьте `--view=forest-study-interior`. Параметр `--size=1920x1080` задаёт разрешение.
