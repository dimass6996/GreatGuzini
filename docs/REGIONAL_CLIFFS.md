# VILLAGE · Скалы всего региона

Данные мастер-плана содержат 28 скальных форм и хребтов. Для них построено 105 участков сплайнов общим протяжением 21,93 км. В набор входят северные вершины, окраины карты, юго-западный отрог, южные склоны Панорамы, восточный хребет, истоки каньона и скалы вокруг поселений. [Карта размещения](../game/captures/regional-cliffs/coverage.png) · [Таблица соответствий и управляющие кривые](../core/src/main/resources/region/regional-cliffs.json)

Управляющие кривые взяты с обнажённых склонов существующих форм рельефа. Высоты подножий и вершин опираются на их исходные отметки. Участки разрываются у дорог, русел и строительных площадок. Для каждого участка можно подобрать профиль, параметры уступов и глубину врезки. На концах новых региональных участков высота и ширина затухают. На склонах между стенами два масштаба рельефа и цвета продолжают залегание породы. Правка основания у инфраструктуры затухает через защитные маски.

Все 105 участков проходят через один генератор сплайновых сечений, замкнутых оснований, опоры модулей и осыпей. На загрузке клиент проверяет наличие привязки для каждого скального элемента мастер-плана. Камеры задаются отдельно и служат для визуальной проверки.

## Контрольные точки

В режиме просмотра доступны 25 точек. Ниже приведены кадры с новых точек, включая окраины и исток каньона. Сборка также повторяет 14 ракурсов предыдущего прохода.

| Место | High | Low |
| --- | --- | --- |
| План региона сверху | [Кадр](../game/captures/regional-cliffs/high/region-regional-cliffs-map.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-cliffs-map.png) |
| Северо-западный массив | [Кадр](../game/captures/regional-cliffs/high/region-regional-northwest.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-northwest.png) |
| Северный горный хребет | [Кадр](../game/captures/regional-cliffs/high/region-regional-north-ridge.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-north-ridge.png) |
| Склон Высокого плато | [Кадр](../game/captures/regional-cliffs/high/region-regional-plateau-flank.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-plateau-flank.png) |
| Скалы у владения R8 | [Кадр](../game/captures/regional-cliffs/high/region-regional-r8-foothills.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-r8-foothills.png) |
| Речная терраса R4 | [Кадр](../game/captures/regional-cliffs/high/region-regional-r4-river-terrace.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-r4-river-terrace.png) |
| Юго-западный отрог | [Кадр](../game/captures/regional-cliffs/high/region-regional-southwest.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-southwest.png) |
| Южные террасы Панорамы | [Кадр](../game/captures/regional-cliffs/high/region-regional-southern-panorama.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-southern-panorama.png) |
| Юго-восточный уступ | [Кадр](../game/captures/regional-cliffs/high/region-regional-southeast.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-southeast.png) |
| Восточная граница | [Кадр](../game/captures/regional-cliffs/high/region-regional-east-border.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-east-border.png) |
| Исток Каменного каньона | [Кадр](../game/captures/regional-cliffs/high/region-regional-canyon-source.png) | [Кадр](../game/captures/regional-cliffs/low/region-regional-canyon-source.png) |
| Панорама всего региона | [Кадр](../game/captures/regional-cliffs/high/region-geology-valley.png) | [Кадр](../game/captures/regional-cliffs/low/region-geology-valley.png) |
| Внутри Каменного каньона | [Кадр](../game/captures/regional-cliffs/high/region-geology-stone-canyon.png) | [Кадр](../game/captures/regional-cliffs/low/region-geology-stone-canyon.png) |
| Усадьба R6 | [Кадр](../game/captures/regional-cliffs/high/region-geology-estate-r6.png) | [Кадр](../game/captures/regional-cliffs/low/region-geology-estate-r6.png) |
| Серебряный каскад | [Кадр](../game/captures/regional-cliffs/high/region-geology-silver-cascade.png) | [Кадр](../game/captures/regional-cliffs/low/region-geology-silver-cascade.png) |

## Запуск

```bash
./gradlew :lwjgl3:run --args='--scene=region --geology-review --quality=high'
./gradlew :core:auditCliff --args=region
./gradlew :lwjgl3:captureRegionGeology :lwjgl3:captureRegionGeologyLow
```

`Tab` переключает контрольные точки, `M` открывает карту, `G` переключает свободную камеру и ходьбу. Для запуска с конкретного места передай, например, `--view=regional-canyon-source`. Отладочные профили и опора доступны через `F4`.

## Автоматические проверки

- Все 105 мешей строятся с замкнутым основанием и торцами. Проверка сопоставляет стыки, контролирует перевороты сечений и проверяет защитные полосы.
- Все 6 085 проверенных точек основания находятся под поверхностью грунта. Аудит подтвердил связность 26 автомобильных маршрутов.
- При подготовке сцены проверено 2 749 положений каменных модулей, валунов и растительности. Из 2 462 позиций с проблемами 1 501 исправлена, 961 исключена из расстановки. Все расчёты опоры выполняются до отрисовки.
- Проверено 15 236 деревьев. Зазоров в выборке опорных точек стволов и нарушений парных интервалов нет. Покрытие крон на прежнем контрольном участке леса составляет 54,6%.

Сборка и 19 тестов JUnit прошли. В итоговых прогонах High и Low получено по 25 кадров из приложения. [Замеры времени кадра](../PERFORMANCE.md#скалы-по-всему-региону)
