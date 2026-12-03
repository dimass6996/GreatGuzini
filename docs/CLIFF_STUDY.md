# VILLAGE · Скальные формы Каменного каньона

## Шесть конфигураций

Все варианты можно посмотреть на контрольном участке Каменного каньона. Камеры, освещение и окружение общие. Ущелье использует существующий западный борт и более высокую стену ближе к реке. Вариант карьера здесь показывает форму искусственного выреза. Площадка карьера по мастер-плану остаётся на своём месте.

| Конфигурация | Характер формы | High, сверху | High, с земли |
| --- | --- | --- | --- |
| `granite-wall` | Большие гранитные плоскости, глубокие разломы и редкие узкие полки | [Кадр](../game/captures/cliff-presets/granite-wall/region-cliff-overview.png) | [Кадр](../game/captures/cliff-presets/granite-wall/region-cliff-across.png) |
| `natural-terrace` | Наклонные ступени разной ширины, местами переходящие в монолит, и пятна растительности | [Кадр](../game/captures/cliff-presets/natural-terrace/region-cliff-overview.png) | [Кадр](../game/captures/cliff-presets/natural-terrace/region-cliff-across.png) |
| `rocky-hill` | Пологие плечи, округлая вершина, слабые швы и отдельные каменные выходы | [Кадр](../game/captures/cliff-presets/rocky-hill/region-cliff-overview.png) | [Кадр](../game/captures/cliff-presets/rocky-hill/region-cliff-across.png) |
| `narrow-gorge` | Высокая отвесная стена и крупные выступы над узким проходом | [Кадр](../game/captures/cliff-presets/narrow-gorge/region-cliff-overview.png) | [Изнутри ущелья](../game/captures/cliff-presets/narrow-gorge/region-cliff-foot.png) |
| `rocky-riverbank` | Низкий известняковый борт у воды, прерывистые полки и россыпь валунов | [Кадр](../game/captures/cliff-presets/rocky-riverbank/region-cliff-overview.png) | [Кадр](../game/captures/cliff-presets/rocky-riverbank/region-cliff-across.png) |
| `stepped-quarry` | Четыре непрерывные ступени и почти плоские стенки выемки | [Кадр](../game/captures/cliff-presets/stepped-quarry/region-cliff-overview.png) | [Кадр](../game/captures/cliff-presets/stepped-quarry/region-cliff-across.png) |

```bash
./gradlew :lwjgl3:run --args='--scene=region --cliff-study --cliff-preset=natural-terrace --quality=high'
./gradlew :core:auditCliff --args=all
./gradlew :lwjgl3:captureCliffPresets
```

Для просмотра любого варианта передай его имя в `--cliff-preset`. Без этого аргумента `--cliff-study` открывает природную террасу. Вариант `original` сохраняет параметры первого массива. [Конфигурации](../core/src/main/resources/region/cliff-presets.json)

### Настройки формы

| Поле | Диапазон | Влияние |
| --- | --- | --- |
| `terraceContinuity` | 0–1 | От доли массивных участков без уступов до непрерывных полок. У концов полка плавно сужается, часть ширины может перейти в соседнюю. |
| `terraceVariation` | 0–1 | Амплитуда плавного изменения высоты и ширины вдоль массива. Также влияет на пятнистость травы. |
| `rockScale` | 0,6–2,6× | Размер готовых каменных модулей и характерная длина вариаций скальной поверхности. |
| `fractureDensity` | 0–2× | Частота разломов для выбранного размера породы. Ноль оставляет стену без разломов. |
| `edgeBevel` | 0–6 м | Дополнительная высота перехода на кромке уступа. Ограничивается соседним пластом. На пологих склонах смягчает плечи и подножие. |
| `geologicalTilt` | −12–12° | Общий угол падения пластов вдоль управляющей кривой. |
| `vegetationCoverage` | 0–1 | Покрытие травой и коэффициент заселения деревьями на пригодных поверхностях массива. |
| `terrainBlending` | 0–1 | Протяжённость перехода в существующий грунт у подножия, концов и тыльной стороны. На сильно выветренных склонах обнажения модулей образуют редкие группы. |

Профили используют те же меши, коллизии и проверку дорожных и водных коридоров. Настройки породы, высот и формы хранятся в JSON. Слой с параметрами варианта переопределяет целые поля основной конфигурации, например `shelves` или `stone`.

## Первый контрольный массив

Контрольный массив находится на восточном борту нижнего Каменного каньона, рядом с дорогой от мастерских к карьеру. Стена длиной 218,76 м и высотой 18–39,31 м имеет четыре профиля уступов. Ширина полок составляет 3,5–7,4 м. Южный выход к дороге оформлен двумя каменными ступенями. На пологих участках растут деревья KayKit. Параметры массива, охранные полосы и камеры хранятся отдельно от мастер-плана. [Конфигурация](../core/src/main/resources/region/cliff-study.json)

## Запуск и проверка

```bash
./gradlew :lwjgl3:run --args='--scene=region --cliff-study --cliff-preset=original --quality=high'
./gradlew :core:auditCliff :core:auditRegion
./gradlew :lwjgl3:captureCliffStudy :lwjgl3:compareCliffStudy :lwjgl3:captureCliffDebug
```

`Tab` и `Shift+Tab` переключают камеры, `G` включает ходьбу с уровня глаз. `F4` последовательно включает бирюзовую управляющую кривую, оранжевые сечения, пурпурные границы модулей и выборочные зелёные коллизионные треугольники, затем показывает все треугольники и возвращает обычный вид. Аргумент `--cliff-baseline` открывает прежний рельеф с теми же камерами.

## Кадры из игры

| Камера | Контрольный массив · High | Исходный рельеф · High | Контрольный массив · Low |
| --- | --- | --- | --- |
| Сверху | [Кадр](../game/captures/cliff-study/high/region-cliff-overview.png) | [Кадр](../game/captures/cliff-study/baseline/region-cliff-overview.png) | [Кадр](../game/captures/cliff-study/low/region-cliff-overview.png) |
| У подножия с уровня глаз | [Кадр](../game/captures/cliff-study/high/region-cliff-foot.png) | [Кадр](../game/captures/cliff-study/baseline/region-cliff-foot.png) | [Кадр](../game/captures/cliff-study/low/region-cliff-foot.png) |
| На противоположном берегу с уровня глаз | [Кадр](../game/captures/cliff-study/high/region-cliff-across.png) | [Кадр](../game/captures/cliff-study/baseline/region-cliff-across.png) | [Кадр](../game/captures/cliff-study/low/region-cliff-across.png) |
| Дорога на карьер с уровня глаз | [Кадр](../game/captures/cliff-study/high/region-cliff-quarry-road.png) | [Кадр](../game/captures/cliff-study/baseline/region-cliff-quarry-road.png) | [Кадр](../game/captures/cliff-study/low/region-cliff-quarry-road.png) |
| Обратный вид вдоль дороги | [Кадр](../game/captures/cliff-study/high/region-cliff-road-side.png) | [Кадр](../game/captures/cliff-study/baseline/region-cliff-road-side.png) | [Кадр](../game/captures/cliff-study/low/region-cliff-road-side.png) |

[Отладочный кадр с кривой, сечениями, модулями и коллизиями](../game/captures/cliff-study/debug/region-cliff-overview.png)

## Геометрия и результаты проверки

- Сплайн Catmull–Rom выбирается по длине дуги. Крутизну задаёт `k = 0.13`, уступы добавляют плавные отступы по высоте. Два слоя OpenSimplex меняют вынос стены на длинах 53 и 12 м. Шум затухает у подножия, верхней границы, концов массива и защитных полос. Продольные разломы и уклон уступов согласуют соседние сечения. [OpenSimplex2, реализация 2D](https://github.com/KdotJPG/OpenSimplex2/blob/master/java/OpenSimplex2.java)
- В контрольном массиве стоят 19 скальных модулей из трёх подготовленных GLB. Шаг учитывает ширину повёрнутого и масштабированного меша вдоль касательной с перекрытием 28%. Минимум на один модуль пришлось 65 треугольников, пересекающих несущую геометрию. У подножия размещено 30 валунов, вероятность убывает экспоненциально на характерной длине 6,2 м. [Новый модуль в Asset Gallery](../game/captures/models/cliff-module-bench-lod0.png)
- Ближний меш стены и плато содержит 10 988 треугольников. Вместе с модулями и осыпью коллизионный индекс содержит 25 876 треугольников. Проверка нашла 1 513 подходящих точек опоры на плато. В локальных стыках с грунтом скрыта 81 из 5 381 проверенных граней лицевой стены.
- Аудит подтвердил связность всех 26 автомобильных маршрутов, отсутствие выступов грунта над полотном и сухой проезд вне мостов. Контроль проверяет поверхность и проходимость обзорной камеры. Транспортная физика относится к отдельному этапу.

С противоположного берега в первом массиве некоторые травяные полки выглядят равномерными полосами. Последующая интеграция использует прерывающиеся полки и дополнительные проверки опоры. [Встроенные скалы региона](REGION_GEOLOGY.md) · [Замеры пилота на Intel UHD](../PERFORMANCE.md#контрольный-массив-каменного-каньона)
