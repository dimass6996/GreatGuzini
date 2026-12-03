# VILLAGE · Расстановка деревьев

Лесные зоны и крупные формы мастер-плана сохранены. Схема посадки применяется в ельниках, сосновых борах, берёзовых, смешанных, горных и прибрежных лесах. Объёмные модели KayKit и берёза Cenji сохранены. Настроены дистанции между стволами, поляны, плавные опушки и отдельные группы подроста. [Правило размещения](../WORLD_DESIGN.md#размещение-деревьев) · [Коэффициенты](../core/src/main/resources/region/forest.json)

## Контрольные виды

| Вид | Кадр из игры |
| --- | --- |
| Изнутри с уровня глаз | [High](../game/captures/forest-spacing/study-high/region-forest-study-interior.png) |
| Просветы между кронами | [High](../game/captures/forest-spacing/study-high/region-forest-study-canopy.png) |
| Вертикальный вид сверху | [High](../game/captures/forest-spacing/study-high/region-forest-study-top.png) |
| Контрольный участок с высоты | [Текущий](../game/captures/forest-spacing/study-high/region-forest-study-aerial.png) · [Тот же ракурс в 1.1](../game/captures/region-rev11/kaykit-high/region-forest-study-aerial.png) |
| Опушка | [High](../game/captures/forest-spacing/study-high/region-forest-study-edge.png) |
| Проход через ельник | [Кадр из прогона](../game/captures/forest-spacing/study-high/route-forest-walk.png) |
| Дорога в полном регионе | [High](../game/captures/forest-spacing/region-high/region-forest-road.png) |
| Масштаб деревьев рядом с домом | [High](../game/captures/forest-spacing/study-high/region-forest-study-scale.png) |
| Полный регион | [План сверху](../game/captures/forest-spacing/region-low/region-plan.png) · [Общий вид](../game/captures/forest-spacing/region-low/region-valley-overview.png) · [Хвойный пояс с высоты](../game/captures/forest-spacing/region-low/region-forest-study-aerial.png) |

[Поле локальной плотности](../game/captures/forest-spacing/maps/local-density.png) · [Стволы и маршрут в контрольном ельнике](../game/captures/forest-spacing/maps/study-density.png) · [Фактическое число деревьев на гектар](../game/captures/forest-spacing/maps/density.png) · [Биомы](../game/captures/forest-spacing/maps/forest-biomes.png)

## Промеры

| Величина | Отдельный ельник | Полный регион |
| --- | ---: | ---: |
| Деревья всего | 174 | 15 817 |
| Деревья в квадрате 150 × 150 м | 167 | 198 |
| Молодые всего | 25 | 1 902 |
| Сомкнутость крон во всём квадрате 150 × 150 м | 36,4% | 47,5% |
| Сомкнутость крон в центральной выборке | 50,7% | 54,6% |
| Сомкнутость в центральном ядре с локальной плотностью от 0,8 | 62,9% | 66,5% |
| Доля центрального ядра под несколькими кронами | 3,2% | 5,7% |
| Ближайшие центры стволов, p10 / p50 / p90 | 4,80 / 8,11 / 12,53 м | 5,38 / 8,52 / 12,42 м |
| Ближайшие просветы, минимум / p10 / p50 / p90 | 1,74 / 4,11 / 6,68 / 10,62 м | 1,50 / 3,83 / 6,70 / 10,15 м |

Покрытие в обеих колонках измерено в одних и тех же мировых координатах. Семь деревьев отдельного ельника находятся на неровной опушке за контрольным квадратом. В полном регионе северный пояс продолжается за его пределами. Доля покрытых точек вычисляется по проекциям листовых треугольников, повёрнутых и масштабированных для каждого дерева. Предыдущий показатель 83,7% был оценкой кругами и считается по другой методике. Молодые деревья в отдельном ельнике имеют высоту 3,4–7,6 м, взрослые хвойные 20,1–33,8 м. В полном регионе встречаются взрослые деревья до 37,5 м.

Движок прошёл 150,6 м с шириной тела 0,72 м и достиг всех 134 точек маршрута. Тот же контроллер обходит стволы и низкую листву при движении на высоте глаз. Склоны и вода проверяются по поверхности региона, а деревья используют измеренный радиус основания и упрощённый объём нижней листвы. [Замеры Intel UHD](../PERFORMANCE.md#расстановка-деревьев)

## Воспроизведение

```bash
./gradlew :lwjgl3:run --args='--scene=region --forest-study --quality=high'
./gradlew :lwjgl3:run --args='--scene=region --quality=high --view=forest-road'
./gradlew :lwjgl3:verifyForestWalk :lwjgl3:captureForestStudy
./gradlew :core:auditForest --args='study build/forest-pass/study'
python3 tools/region/review_maps.py core/build/forest-pass/study game/captures/forest-spacing/maps
```

`Tab` меняет контрольный вид, `G` переключает полёт и высоту глаз, `WASD` перемещает камеру. Промеры подготовленных GLB обновляются командой `python3 tools/assets/measure_forest.py`.
