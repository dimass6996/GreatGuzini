# Одежда Character Customization Lab

Шесть предметов одежды пересобраны из сшитых панелей под утверждённые пропорции персонажа. Съёмка ниже включает общий вид, плечи, кромки, обувь и крайние фазы движения. [Три комплекта в libGDX](game/captures/character-customization/lineup.png) · [Ракурсы и крупные планы](game/captures/character-customization/wardrobe-sheet.jpg) · [Сравнение выкроек](game/captures/character-customization/pattern-comparison.jpg)

## Запуск

```bash
./gradlew :lwjgl3:runCharacterCustomization
```

Команда рассчитана на Java 21. На этой Fedora Java 21 передавалась через `JAVA_HOME=/usr/lib/jvm/java-21`.

Клавиши **1–3** выбирают персонажа, **V** переключает общий вид и крупный план. Перетаскивание вращает камеру, колесо приближает. **F1–F6** открывают виды спереди, сбоку, сзади, лицо, обувь и одежду. **Tab** меняет слот, **←/→** выбирают предмет, **↑/↓** меняют отделку. **Пробел** выбирает клип, **P** приостанавливает движение, **R** восстанавливает образ.

## Модели

| Образ | Верх | Низ | Пара обуви |
| --- | ---: | ---: | ---: |
| Country driver | Синяя куртка · 9 556 | Спортивные брюки · 5 448 | Кроссовки · 7 224 |
| Town gentleman | Рубашка · 7 074 | Классические брюки · 5 372 | Лакированные туфли · 6 536 |
| Garden regular | Футболка · 5 818 | Шорты · 4 948 | Шлёпанцы · 2 012 |

Количество треугольников шести предметов одежды снизилось с **191 152 до 38 216**. Носки под закрытой обувью добавляют 720 треугольников на персонажа.

- **Спортивный комплект.** У пройм и брюк новая топология с общими вершинами. Три белые полосы проходят по ткани от верхней части рукавов и вдоль штанин. В выкройке полосы размещены по дуге с номинальной шириной 17 мм и промежутком 10 мм. Воротник, манжеты и нижняя кромка сформированы в сетке ткани. У молнии есть планка, зубья и бегунок, у карманов объёмные входы.
- **Классический комплект.** Рубашка с короткими рукавами, округлой окантовкой, отложным воротником, передней планкой и пуговицами. Брюки имеют отдельный пояс со шлёвками и карманы. Сохранены чёрные лакированные туфли.
- **Дачный комплект.** Футболка со свободным низом и накладным карманом, короткие брюки с подворотами и карманами. Сохранены панама и шлёпанцы.

Панели построены по сечениям тела в Blender 4.5.6. Посадка корректируется по поверхности утверждённой модели. Веса берутся с исходного скиннинга и сглаживаются вдоль сетки ткани. Толщина оболочки составляет 13 мм у костюма и 9 мм у остальных предметов. Закрытые участки скрываются материалами копии тела в лаборатории. Маска у воротника учитывает его проём и оставляет кожу внутри манжет. Исходные GLB тела, обуви, головных уборов и усов совпали побайтово с версией до правок. [Каталог и GLB](core/src/main/resources/character-lab/)

В Blender верх, низ и сохранённая обувь лежат в отдельных группах. Система сборки в лаборатории использует прежние артикулы, отдельные слоты и смену цвета. [Редактируемый Blender-файл](game/Person%20model/Clothing/village-clothing.blend) · [Сечения и выкройки](tools/assets/character_clothing_patterns.py) · [Экспорт одежды](tools/assets/prepare_character_clothes.py)

## Игровые кадры

| Образ | Ракурсы | Крупные планы | Движение |
| --- | --- | --- | --- |
| Country driver | [Спереди](game/captures/character-customization/country-driver-front.png) · [сбоку](game/captures/character-customization/country-driver-side.png) · [сзади](game/captures/character-customization/country-driver-rear.png) | [Куртка](game/captures/character-customization/country-driver-top.png) · [брюки](game/captures/character-customization/country-driver-cuffs.png) · [плечи сзади](game/captures/character-customization/country-driver-shoulders-rear.png) | [Пять клипов в двух фазах](game/captures/character-customization/country-driver-motion.jpg) |
| Town gentleman | [Спереди](game/captures/character-customization/town-gentleman-front.png) · [сбоку](game/captures/character-customization/town-gentleman-side.png) · [сзади](game/captures/character-customization/town-gentleman-rear.png) | [Рубашка](game/captures/character-customization/town-gentleman-top.png) · [брюки](game/captures/character-customization/town-gentleman-cuffs.png) · [плечи сзади](game/captures/character-customization/town-gentleman-shoulders-rear.png) | [Пять клипов в двух фазах](game/captures/character-customization/town-gentleman-motion.jpg) |
| Garden regular | [Спереди](game/captures/character-customization/garden-regular-front.png) · [сбоку](game/captures/character-customization/garden-regular-side.png) · [сзади](game/captures/character-customization/garden-regular-rear.png) | [Футболка](game/captures/character-customization/garden-regular-top.png) · [шорты](game/captures/character-customization/garden-regular-cuffs.png) · [плечи сзади](game/captures/character-customization/garden-regular-shoulders-rear.png) | [Пять клипов в двух фазах](game/captures/character-customization/garden-regular-motion.jpg) |

Все 67 PNG сняты средствами libGDX. Контактные листы составлены из этих кадров. Низкие ракурсы показывают [спортивный комплект](game/captures/character-customization/country-driver-hem-low.png), [рубашку и брюки](game/captures/character-customization/town-gentleman-hem-low.png) и [футболку и шорты](game/captures/character-customization/garden-regular-hem-low.png). По клипам доступны [Idle](game/captures/character-customization/animation-idle.png), [Walk](game/captures/character-customization/animation-walk.png), [Run](game/captures/character-customization/animation-run.png), [Jump](game/captures/character-customization/animation-jump.png), [Interact](game/captures/character-customization/animation-interact.png) и [Wave](game/captures/character-customization/animation-wave.png).

## Проверка и производительность

- **122 теста Gradle** прошли без ошибок. В лаборатории проверены все сочетания трёх вариантов верха и трёх вариантов низа. Прогон сравнил трансформации костей одежды и тела в **972 позах** во всех шести клипах с шагом 1/30 секунды. Визуальная проверка использовала спереди, сбоку и сзади, крупные планы и две фазы каждого активного клипа. [Журнал игры и тестов](game/captures/character-customization/runtime.log)
- Проверка GLB подтвердила совпадение исходных треугольников тела, UV, нормалей, весов, обратных матриц привязки и данных клипов. После сварки вершин по координатам каждое ребро на всех шести предметах принадлежит двум граням. Для куртки и брюк проверены шесть связных белых полос, по три с каждой стороны. Также проверены конечность координат, нормализация весов и симметрия сохранённой обуви. [Скрипт проверки](tools/assets/verify_character_clothes.py)
- На Intel Core i7‑13620H и **Intel UHD Raptor Lake**, Fedora 43, Mesa 25.3.6 и **1280 × 720** три бегущих персонажа дали **51,95 FPS**. Средний кадр **19,25 мс**, p95 **28,51 мс**, **134 draw calls**. Замер включает 90 кадров прогрева и 180 кадров с ожиданием GPU через `glFinish`. Сцена регистрирует 190 572 треугольника персонажей с учётом скрываемых участков тела. Счётчик отрисовки на последнем кадре дал 887 436 поданных индексов за все проходы сцены. [Исходный замер](game/captures/character-customization/performance.csv)

При предельном приближении ещё различимы линии контакта кожи с краем ворота и запястья. Скриншоты фиксируют выбранные фазы клипов, а проверка 972 поз сравнивает трансформации костей по всему циклу.

Повторный захват и тесты запускаются одной командой.

```bash
./gradlew :lwjgl3:captureCharacterCustomization test
```
