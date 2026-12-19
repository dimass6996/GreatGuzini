# Редактор персонажа — визуальная доработка

Исходный снимок проекта сохранён в ветке `snapshot/character-creator-before-polish` на коммите `8b2f354`. Контрольные кадры сняты прежней версией редактора при 1280 × 720.

## Интерфейс и сцена

- Размер основной подписи вырос с 14 до 20 пикселей при 1280 × 720. Шаг между ползунками вырос с 39 до 63, размер ползунка с 14 до 24, нижние действия с 29 до 41, категории с 49 до 64. Основная кнопка подтверждения занимает всю ширину панели.
- Подписи, вкладки, карточки моделей, названия движений, сообщения и диалог подтверждения переведены на русский. Кириллица включена в атласы STIX Two Text и Cantarell. Идентификаторы вещей и параметров в JSON сохраняют совместимость.
- Панель прокручивается колёсиком и перетаскиванием бегунка. У ползунков, карточек, цветов и кнопок есть состояния наведения, нажатия и выбора. Ширина панели подстраивается под окно.
- Сцена состоит из деревянного крыльца с ящиком моркови, ограды и лавки, рельефного двора с дорожкой и цветами и хвойного леса в воздушной перспективе. Тёплый боковой ключевой свет, заполняющий свет неба и слабый контровой свет разделяют материалы. Дальние деревья собраны в отдельный батч и остаются за пределами локального прохода теней.

[До и после](game/captures/character-creator-polish/comparison.jpg) · [Общий план двора](game/captures/character-creator-polish/after/yard-wide.png)

### Вкладки

| Размер | Тело | Голова | Лицо | Волосы и усы | Одежда |
| --- | --- | --- | --- | --- | --- |
| 1280 × 720 | [Кадр](game/captures/character-creator-polish/after/categories/01-body.png) | [Кадр](game/captures/character-creator-polish/after/categories/02-head.png) | [Кадр](game/captures/character-creator-polish/after/categories/03-face.png) | [Кадр](game/captures/character-creator-polish/after/categories/04-hair.png) | [Кадр](game/captures/character-creator-polish/after/categories/05-wardrobe.png) |
| 1920 × 1080 | [Кадр](game/captures/character-creator-polish/1080p/categories/01-body.png) | [Кадр](game/captures/character-creator-polish/1080p/categories/02-head.png) | [Кадр](game/captures/character-creator-polish/1080p/categories/03-face.png) | [Кадр](game/captures/character-creator-polish/1080p/categories/04-hair.png) | [Кадр](game/captures/character-creator-polish/1080p/categories/05-wardrobe.png) |

[Тело после изменения размера того же окна](game/captures/character-creator-polish/after/resized-1030x620.png) · [Гардероб после изменения размера](game/captures/character-creator-polish/after/resized-wardrobe.png)

### Модели из библиотеки

| Ассет | Использование |
| --- | --- |
| `hearth-deck`, `porch-steps`, `rail-2` | Настил, ступени и ограда из игровых строительных наборов |
| Cenji · Low Poly Nature & Forest Mega Pack | Лавка, садовый фонарь, пень, белые и синие цветы |
| Quaternius · Stylized Nature MegaKit Standard | Сосны Tall и Spreading, ели Column и Broad, лиственные деревья Spread и Round, трава Meadow Grass и цветущие кусты |
| `birch`, `fern`, `river-boulder` | Берёза, папоротники и камень из подготовленной библиотеки ландшафта |
| KayKit · Forest Nature Pack Free | Кустарник |
| KayKit · Restaurant Bits | Ящик с морковью `crate_carrots`, упакован в GLB для сцены |
| Kenney · Furniture Kit и City Kit Suburban | Горшки с растениями и небольшой дом за оградой |

Источники и лицензии существующего набора указаны в [каталоге ассетов](ASSET_CATALOG.json) и [лицензиях](ASSET_LICENSES.md). Рельеф и дорожка собраны внутри редактора в одной сетке с плавными переходами цвета.

## Усы и деформация

Двенадцать вариантов пересобраны в Blender как замкнутые объёмные оболочки. Контуры вручную заданы сечениями, от тонкого карандаша до подковы и крупных завитков. В сетках от **1 316 до 2 324 треугольников**. Все 12 GLB повторно импортированы в Blender 4.5.6. После сварки совпадающих вершин каждое ребро принадлежит двум граням.

Посадка использует поверхность исходной головы. При изменении размера усов пересчитывается точка опоры, затем применяется общая деформация лица и крепление к кости головы. Увеличение носа теперь раскрывает объём от основания вверх. Это сохраняет область над губой при сильном увеличении и асимметрии глаз.

[Исходник Blender](game/Person%20model/Clothing/creator-moustaches.blend) · [Генератор](tools/assets/polish_creator_moustaches.py) · [Кадры усов](game/captures/character-creator-polish/after/moustaches/)

### Проверка одежды

Сценарий использует координаты видимых элементов интерфейса и тот же обработчик мыши, что обычный запуск. Семь сохранённых образов проверены в покое, при ходьбе, беге и прыжке. Для каждой группы одежды сняты также боковой и задний ракурсы.

| Пропорции | Комплект | Игровые кадры |
| --- | --- | --- |
| Максимальная полнота | Спортивный | [Покой](game/captures/character-creator-polish/after/extremes/01-max-fullness.png) · [сбоку](game/captures/character-creator-polish/after/fit/01-max-fullness-side.png) · [бег](game/captures/character-creator-polish/after/motion/01-max-fullness-run.png) |
| Минимальная полнота | Классический | [Покой](game/captures/character-creator-polish/after/extremes/02-min-fullness.png) · [прыжок](game/captures/character-creator-polish/after/motion/02-min-fullness-jump.png) |
| Низкий и широкий | Дачный | [Покой](game/captures/character-creator-polish/after/extremes/03-short-wide.png) · [сзади](game/captures/character-creator-polish/after/fit/03-short-wide-back.png) · [ходьба](game/captures/character-creator-polish/after/motion/03-short-wide-walk.png) |
| Высокий и узкий | Спортивный | [Покой](game/captures/character-creator-polish/after/extremes/04-tall-narrow.png) · [бег](game/captures/character-creator-polish/after/motion/04-tall-narrow-run.png) |
| Большой живот и короткие ноги | Классический | [Покой](game/captures/character-creator-polish/after/extremes/05-big-belly-short-legs.png) · [сбоку](game/captures/character-creator-polish/after/fit/05-big-belly-short-legs-side.png) · [прыжок](game/captures/character-creator-polish/after/motion/05-big-belly-short-legs-jump.png) |
| Большая голова и небольшое туловище | Дачный | [Покой](game/captures/character-creator-polish/after/extremes/06-large-head-small-torso.png) · [бег](game/captures/character-creator-polish/after/motion/06-large-head-small-torso-run.png) |
| Асимметричные глаза и крупный нос | Спортивный | [Покой](game/captures/character-creator-polish/after/extremes/07-asymmetric-face.png) · [усы в три четверти](game/captures/character-creator-polish/after/moustaches/curled-three-quarter.png) · [прыжок с усами](game/captures/character-creator-polish/after/moustaches/curled-jump.png) |

[Все кадры движений](game/captures/character-creator-polish/after/motion/) · [Семь профилей JSON](game/captures/character-creator-polish/after/profiles/)

При крайних сочетаниях коротких ног, широкого корпуса и больших ступней штанина и обувь могут касаться. На отдельных фазах с широкой шеей заметна линия контакта воротника с кожей. Для дальнейшей коррекции подходят локальные поправки по позе в этих зонах, с сохранением диапазонов ползунков.

## Проверки и производительность

Все 36 ползунков проверены через графический интерфейс на минимуме, максимуме и исходном положении. Прогон 1280 × 720 выполнил 282 действия, сохранил семь разных профилей и проверил отмену, повтор, сброс, загрузку и подтверждение. Прогон 1920 × 1080 проверил раскладку пяти вкладок. Также проверены изменение размера окна с 1280 × 720 до 1030 × 620 и обычный запуск в видимом окне. Прошли 128 тестов Gradle.

Intel Core i7‑13620H, Intel UHD Graphics Raptor Lake, Fedora 43, Mesa 25.3.6. Каждый замер использует 90 кадров прогрева и 180 кадров с ожиданием GPU через `glFinish`. Сцена снимается с анимированным персонажем, двором и интерфейсом. Исходный замер сделан в предыдущем прогоне с другим профилем персонажа.

| Сцена | Размер | Среднее, FPS | Средний кадр, мс | p95, мс | Draw calls |
| --- | ---: | ---: | ---: | ---: | ---: |
| Исходная | 1280 × 720 | 40,78 | 24,52 | 34,51 | 176 |
| Доработанная | 1280 × 720 | 47,29 | 21,15 | 27,80 | 186 |
| Доработанная | 1920 × 1080 | 40,05 | 24,97 | 28,77 | 186 |

[Исходный CSV](game/captures/character-creator-polish/before/performance.csv) · [CSV 1280 × 720](game/captures/character-creator-polish/after/performance.csv) · [CSV 1920 × 1080](game/captures/character-creator-polish/1080p/performance.csv)

## Запуск

```bash
./gradlew :lwjgl3:runCharacterCreator
```

Сценарий повторной проверки при 1280 × 720 запускается через `./gradlew :lwjgl3:captureCharacterCreator test`. Он сохраняет тестовые JSON в каталоге съёмки.
