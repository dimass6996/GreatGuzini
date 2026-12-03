# VILLAGE · Скалы и опора природных моделей

Этот отчёт фиксирует первые восемь встроенных массивов. В актуальном регионе каждый скальный элемент мастер-плана привязан к генератору. [Полный регион и актуальные кадры](REGIONAL_CLIFFS.md)

Восемь участков длиной около 1,71 км используют существующий генератор скальных профилей. Положение русел, дорог, мостов, домов и площадок задано утверждённым мастер-планом. [Мастер-план региона](../core/src/main/resources/region/master-plan.json) · [Массивы, камеры и коэффициенты](../core/src/main/resources/region/geology.json)

| Участок | Профиль |
| --- | --- |
| Нижний Каменный каньон, терраса R6 и склон R10 | `natural-terrace` |
| Ближний борт Каменного каньона | `narrow-gorge` |
| Западная стена Серебряного каскада | `granite-wall` |
| Нижний берег Серебряного каскада | `rocky-riverbank` |
| Восточное плечо Долины валунов | `rocky-hill` |
| Голова промышленного карьера B4 | `stepped-quarry` |

## Запуск

```bash
./gradlew :lwjgl3:run --args='--scene=region --geology-review --quality=high'
./gradlew :core:auditCliff --args=region
./gradlew :lwjgl3:compareRegionGeology :lwjgl3:captureRegionGeology :lwjgl3:captureRockSupport
```

`Tab` и `Shift+Tab` переключают ракурсы, `G` задаёт ходьбу с уровня глаз. `F4` показывает сечения, границы модулей, коллизионные треугольники и опору. В режиме опоры зелёным отмечены точки основания, голубым — контакт задней стороны со стеной, красным — зазоры, включая отбракованные положения, оранжевым — глубина врезки. В правой части строки состояния видны параметры ближайшей принятой модели. [Скриншот режима опоры](../game/captures/region-geology/support/region-geology-foot.png)

## Кадры из игры

| Ракурс | До, High | После, High | После, Low |
| --- | --- | --- | --- |
| Нижние террасы каньона сверху | [Кадр](../game/captures/region-geology/before/region-geology-overhead.png) | [Кадр](../game/captures/region-geology/high/region-geology-overhead.png) | [Кадр](../game/captures/region-geology/low/region-geology-overhead.png) |
| С противоположного берега | [Кадр](../game/captures/region-geology/before/region-geology-opposite-bank.png) | [Кадр](../game/captures/region-geology/high/region-geology-opposite-bank.png) | [Кадр](../game/captures/region-geology/low/region-geology-opposite-bank.png) |
| У подножия на высоте глаз | [Кадр](../game/captures/region-geology/before/region-geology-foot.png) | [Кадр](../game/captures/region-geology/high/region-geology-foot.png) | [Кадр](../game/captures/region-geology/low/region-geology-foot.png) |
| Снизу вверх вдоль массива | [Кадр](../game/captures/region-geology/before/region-geology-underside.png) | [Кадр](../game/captures/region-geology/high/region-geology-underside.png) | [Кадр](../game/captures/region-geology/low/region-geology-underside.png) |
| Вдоль горной дороги | [Кадр](../game/captures/region-geology/before/region-geology-mountain-road.png) | [Кадр](../game/captures/region-geology/high/region-geology-mountain-road.png) | [Кадр](../game/captures/region-geology/low/region-geology-mountain-road.png) |
| С вершины скальной террасы | [Кадр](../game/captures/region-geology/before/region-geology-terrace-top.png) | [Кадр](../game/captures/region-geology/high/region-geology-terrace-top.png) | [Кадр](../game/captures/region-geology/low/region-geology-terrace-top.png) |
| Стык террасы R6 с грунтом | [Кадр](../game/captures/region-geology/before/region-geology-ground-join.png) | [Кадр](../game/captures/region-geology/high/region-geology-ground-join.png) | [Кадр](../game/captures/region-geology/low/region-geology-ground-join.png) |
| Переход каменистого холма в лес | [Кадр](../game/captures/region-geology/before/region-geology-forest-edge.png) | [Кадр](../game/captures/region-geology/high/region-geology-forest-edge.png) | [Кадр](../game/captures/region-geology/low/region-geology-forest-edge.png) |
| Серебряный каскад | [Кадр](../game/captures/region-geology/before/region-geology-silver-cascade.png) | [Кадр](../game/captures/region-geology/high/region-geology-silver-cascade.png) | [Кадр](../game/captures/region-geology/low/region-geology-silver-cascade.png) |
| Каменный каньон | [Кадр](../game/captures/region-geology/before/region-geology-stone-canyon.png) | [Кадр](../game/captures/region-geology/high/region-geology-stone-canyon.png) | [Кадр](../game/captures/region-geology/low/region-geology-stone-canyon.png) |
| Усадьба R6 на возвышенности | [Кадр](../game/captures/region-geology/before/region-geology-estate-r6.png) | [Кадр](../game/captures/region-geology/high/region-geology-estate-r6.png) | [Кадр](../game/captures/region-geology/low/region-geology-estate-r6.png) |
| Густой лес на высоте глаз | [Кадр](../game/captures/region-geology/before/region-geology-forest-interior.png) | [Кадр](../game/captures/region-geology/high/region-geology-forest-interior.png) | [Кадр](../game/captures/region-geology/low/region-geology-forest-interior.png) |
| Панорама всего региона | [Кадр](../game/captures/region-geology/before/region-geology-valley.png) | [Кадр](../game/captures/region-geology/high/region-geology-valley.png) | [Кадр](../game/captures/region-geology/low/region-geology-valley.png) |
| Карьер B4 | [Кадр](../game/captures/region-geology/before/region-geology-quarry.png) | [Кадр](../game/captures/region-geology/high/region-geology-quarry.png) | [Кадр](../game/captures/region-geology/low/region-geology-quarry.png) |

## Как проверяется опора

- `CliffProfile` меняет наклон и высоту стены коррелированным шумом с масштабом порядка сотни метров. Уступы сужаются до нуля, передают часть ширины соседним полкам и меняют наклон вдоль кривой. Геологические разломы, высоты и длины уступов регулируются отдельно по участкам. [Настройки пресетов](CLIFF_STUDY.md#настройки-формы)
- Скальная масса имеет заглублённое основание, тыл и закрытые торцы. Переход на землю и длина затухания заданы для обоих концов отдельно. У водопада подгоняется только локальное ложе по существующему профилю русла.
- `CliffAssets` измеряет габариты, нижнюю оболочку и обе задние стороны GLB по треугольникам после импорта. `NaturalPlacement` проверяет трансформированные точки относительно грунта, замкнутого скального массива и уже укоренённых поверхностей. Коррекция меняет высоту, наклон валуна и вынос вдоль нормали стены. Вариант считается принятым после проверки контакта и защитных полос. Формулы, ограничения и исходные факторы заглубления заданы в конфигурации.
- Для модулей начальный шаг зависит от ширины по касательной и перекрытия. Поддержка проверяется на несущем массиве, а швы держит непрерывный меш. Осыпь использует экспоненциальное затухание плотности и кластеризацию, размер валунов убывает с удалением.
- Лес использует те же измеренные стволы и кроны и прежний парный Poisson Disk. При редактировании поверхности пересаживаются только затронутые деревья. Опора проверяется в центре и в восьми точках по радиусу ствола. Трава, кусты и папоротник на полках проходят проверку основания по геометрии, уклону и маскам.
- Проверки выполняются при загрузке. Клиент хранит три LOD скальных стен, отсекает чанки и переиспользует GLB и материалы. [Измерения кадра](../PERFORMANCE.md#скалы-и-опора-моделей-в-регионе)

## Результаты проверки

| Группа | Проверено позиций | С проблемой при проверке | Исправлено | Отбраковано | Наибольший зазор принятого основания |
| --- | ---: | ---: | ---: | ---: | ---: |
| Модули стены | 57 | 49 | 25 | 24 | 0,081 м |
| Осыпь | 173 | 160 | 120 | 40 | 0,031 м |
| Авторские камни | 18 | 12 | 4 | 8 | 0,000 м |
| Лесной подлесок | 174 | 97 | 97 | 0 | 0,039 м |
| Растительность на уступах | 66 | 52 | 50 | 2 | 0,032 м |
| **Всего** | **488** | **370** | **296** | **74** | **0,081 м** |

Десять прежних отдельных скальных моделей заменены стеной или её уступами. Из 692 деревьев в затронутых зонах у 150 скорректирована высота, 75 сняты из-за новой поверхности, масок или расстояний. На подходящих участках посеяно 58 новых деревьев. Проверено 15 800 размещённых деревьев. Замеренный зазор опорных точек стволов — 0 м, нарушений парных интервалов нет. Покрытие крон в контрольной выборке леса сохранилось на 54,6%.

Аудит проверил 651 точку основания восьми скал. Все точки находятся под грунтом. Сетка грунта не выступает над 26 автомобильными маршрутами. На центральных 84% ширины полотна каскада пробы не выявили выступов грунта. Сборка и 19 тестов JUnit прошли.
