# VILLAGE · Первая сборка региона

[Референс и карта рядом](../game/captures/region/master-plan-comparison.jpg) · [Карта с метками](../game/captures/region/region-plan.png) · [Общий вид долины](../game/captures/region/region-valley-overview.png) · [Размеры и дорожный аудит](REGION_METRICS.md)

В клиенте представлены крупные формы рельефа и водная система, дороги и мосты, лесные массивы из каталожных моделей, 11 домов с выделенными владениями, торговый центр и предприятия. Восточное владение у залива — R2, западное — R11.

## Осмотр в игре

```bash
./gradlew :lwjgl3:run --args='--scene=region --quality=high'
```

`M` открывает карту. `Tab` листает контрольные виды, `Shift+Tab` листает обратно. `G` переключает свободную камеру и глаз на высоте 1,65 м над поверхностью. Для полёта используйте `WASD`, правую кнопку мыши и `Q/E`. `F12` сохраняет кадр. Команды подготовки GLB приведены в [README](../README.md).

Для просмотра на `Medium` замени аргумент на `--quality=medium`, а для повторения замеров используй `--quality=low`. Medium и High включают MSAA 4× и используют карты теней 3072² и 4096² соответственно. [Low](../game/captures/region/region-conifer-belt.png) · [Medium](../game/captures/region/quality/medium/region-conifer-belt.png) · [High](../game/captures/region/quality/high/region-conifer-belt.png)

| Клавиша | Маршрут | Кадр |
| --- | --- | --- |
| 1 | Основная дорога через оба автомобильных моста | [Шоссе](../game/captures/region/route-highway.png) |
| 2 | Западное русло от каскада до залива | [Река](../game/captures/region/route-river.png) |
| 3 | Лесной подъём до усадьбы R7 | [Высокое плато](../game/captures/region/route-plateau.png) |

## Контрольные позиции

- [Вид с холма R1](../game/captures/region/region-panorama.png) показывает залив, реку, луг и торговую территорию.
- [Серебряный каскад](../game/captures/region/region-silver-cascade.png), [Каменный каньон](../game/captures/region/region-canyon.png) и [хвойный пояс](../game/captures/region/region-conifer-belt.png) показывают масштаб пород и деревьев.
- [Западное шоссе](../game/captures/region/region-highway-west.png), [пешеходный мост](../game/captures/region/region-meadow-bridge.png), [залив](../game/captures/region/region-bay.png) и [высокое плато](../game/captures/region/region-high-plateau.png) показывают связь маршрутов с рельефом.
- [Восточное владение R2](../game/captures/region/region-east-bay-r2.png) и [западное владение R11](../game/captures/region/region-west-bay-r11.png) дают сравнить дома и пространство дворов.
- Виды [торгового центра](../game/captures/region/region-village-centre.png), [логистической площадки](../game/captures/region/region-depot.png), [полей и предприятий](../game/captures/region/region-farm-and-works.png) и [карьера](../game/captures/region/region-quarry.png) показывают габариты застройки.

Все PNG сняты из игры. Контрольные точки, направления и маршруты хранятся в [master-plan.json](../core/src/main/resources/region/master-plan.json). Поле зрения перспективной камеры составляет 58°. Эти параметры образуют базу для сопоставления со второй сборкой.
