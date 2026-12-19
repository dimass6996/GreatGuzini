# Посадка рук в редакторе персонажа

## Причина

Полнота, ширина и глубина увеличивали туловище, а клипы продолжали вести локти и кисти по траекториям, рассчитанным на исходную фигуру. У крайнего укорочения рук была дополнительная причина. Резкий спад деформации у плеча в сочетании с расширением туловища складывал сетку около проймы. Это проявлялось и на коже, и на рукаве.

## Изменения

- В `CharacterMorph` расширение корпуса плавно продолжается через пройму в плечо. Укорочение руки теперь сводится к плавному сжатию вдоль руки. Кисть остаётся ниже вместо того, чтобы подтягиваться к подмышке. Диапазоны параметров сохранены.
- `ArmClearance` подстраивает восемь сечений туловища под текущие пропорции. После расчёта кадра клипа пять ориентиров от плеча до кисти проверяются в системе координат груди. Плечевой пояс получает смещение вбок и немного вперёд. При необходимости цепь поворачивается от туловища. Поправка к повороту ограничена 31°.
- `AvatarGeometry` применяет одну поправку к матрицам костей тела и одежды. Перемещение частично передаётся ключице, поэтому переход у плеча плавнее. У цепи плечо–локоть–кисть сохраняются расстояния в текущей позе. Исходные GLB, скелет, веса, клипы и формат профиля остались прежними. Для обычной и худой фигур коррекция позы отключена.

## Игровая проверка

[Одинаковые позы до и после](game/captures/character-creator-arms/comparison-idle.jpg) · [Движение до и после](game/captures/character-creator-arms/comparison-motion.jpg)

Сценарий меняет параметры и одежду через кнопки и ползунки настоящего редактора. Он записал пять совпадающих пар профилей и использовал шаг 1/60 секунды для сравнения фаз. Проверены спортивный, классический и дачный комплекты, ожидание, ходьба, бег и прыжок. Кадры после исправления включают начало, середину и конец движений.

| Фигура | До | После |
| --- | --- | --- |
| Большой живот и короткие руки | [Покой](game/captures/character-creator-arms/before/01-belly-short-arms/idle-angle.png) | [Покой](game/captures/character-creator-arms/after/01-belly-short-arms/idle-angle.png) · [прыжок](game/captures/character-creator-arms/after/01-belly-short-arms/jump-middle.png) |
| Большой живот и толстые руки | [Покой](game/captures/character-creator-arms/before/02-belly-thick-arms/idle-angle.png) | [Покой](game/captures/character-creator-arms/after/02-belly-thick-arms/idle-angle.png) · [бег](game/captures/character-creator-arms/after/02-belly-thick-arms/run-middle.png) |
| Большой живот и короткие ноги | [Покой](game/captures/character-creator-arms/before/03-belly-short-legs/idle-angle.png) | [Покой](game/captures/character-creator-arms/after/03-belly-short-legs/idle-angle.png) · [ходьба](game/captures/character-creator-arms/after/03-belly-short-legs/walk-middle.png) |
| Широкий корпус и маленькие кисти | [Покой](game/captures/character-creator-arms/before/04-wide-small-hands/idle-angle.png) | [Покой](game/captures/character-creator-arms/after/04-wide-small-hands/idle-angle.png) · [бег](game/captures/character-creator-arms/after/04-wide-small-hands/run-middle.png) |
| Безумный образ | [Покой](game/captures/character-creator-arms/before/05-wild/idle-angle.png) | [Покой](game/captures/character-creator-arms/after/05-wild/idle-angle.png) · [прыжок](game/captures/character-creator-arms/after/05-wild/jump-middle.png) |

При сочетании живота 100%, полноты около 82% и длины рук −100% кисть снова читается снаружи туловища. На некоторых ракурсах остаётся локальное касание внутреннего края спортивной манжеты. При максимальной толщине рук на отдельных кадрах бега видна складка у запястья. Поправка опирается на приближённый объём туловища, её точность ограничена на стыках одежды и кожи.

Прошли **132 теста Gradle**. Добавленные проверки охватывают отсутствие поправки на обычной и худой фигурах, вынос короткой руки, сохранение длин сегментов, симметрию реакции левой и правой рук и порядок вершин при укорочении у плеча.

## Производительность

Intel UHD Graphics Raptor Lake, Mesa 25.3.6, 1280 × 720. В обоих прогонах измерены 180 кадров после 90 кадров прогрева с ожиданием GPU через `glFinish`. Измерялся один и тот же безумный образ в беге.

| Версия | FPS | Средний кадр, мс | p95, мс | Draw calls |
| --- | ---: | ---: | ---: | ---: |
| До | 44,63 | 22,41 | 28,04 | 186 |
| После | 52,51 | 19,04 | 22,28 | 186 |

В этих прогонах падения FPS не обнаружено. Коррекция работает на CPU с ограниченным числом проверок и переиспользует матрицы. [Замер до](game/captures/character-creator-arms/before/performance.csv) · [Замер после](game/captures/character-creator-arms/after/performance.csv)

## Повтор проверки

```bash
./gradlew :lwjgl3:runCharacterCreator
./gradlew :lwjgl3:captureCharacterCreatorArms test
```
