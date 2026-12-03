# VILLAGE

Трёхмерная социально-экономическая песочница для 4–12 друзей. Asset Gallery показывает библиотеку GLB. Nature Prototype посвящён природному участку около 250 × 250 м. Region Review 1 позволяет проверить географию основного региона по утверждённому мастер-плану.

## Запуск

Нужны JDK 21, Python 3 и локальные архивы в `game/asset Library`. Blender нужен при первом экспорте и при изменениях исходников или настроек экспорта. Gradle Wrapper загружает зависимости при первом запуске.

```bash
export JAVA_HOME=/usr/lib/jvm/java-21
python3 tools/assets/pipeline.py unpack
python3 tools/assets/pipeline.py prepare --blender /путь/к/blender
./gradlew build
./gradlew :lwjgl3:run
./gradlew :lwjgl3:runBuildingKit
./gradlew :lwjgl3:run --args='--scene=nature --quality=low'
./gradlew :lwjgl3:run --args='--scene=region --terrain-review --quality=low'
./gradlew :lwjgl3:run --args='--scene=region --environment-art --quality=high'
./gradlew :lwjgl3:run --args='--scene=region --geology-review --quality=high'
./gradlew :lwjgl3:run --args='--scene=region --forest-study --quality=high'
./gradlew :lwjgl3:run --args='--scene=region --cliff-study --quality=high'
```

Распакованные наборы находятся в [game/assets/unpacked](game/assets/unpacked), их состав указан в [описи](docs/asset-inventory.json). В этой рабочей директории Blender 5.2.3 найден по пути `../tihomirye/assets/work/blender-5.2.3-linux-x64/blender`. Можно опустить `--blender`, если команда `blender` доступна в `PATH` или все нужные GLB уже подготовлены и кеш экспорта сохранён.

В режимах разработки `WASD` перемещает камеру, удержание правой кнопки мыши включает поворот, `Q/E` меняет высоту в полёте, `-/+` регулирует скорость, `Shift` ускоряет движение, `G` задаёт высоту глаз, а `F12` сохраняет кадр. В Asset Gallery и Nature Prototype `L` меняет свет.

На тачпаде нажмите `C` и ведите **одним пальцем**, чтобы поворачивать камеру. Нажмите `C` ещё раз, чтобы вернуть курсор. Этот режим работает в полёте и на уровне глаз.

| Режим | Дополнительное управление |
| --- | --- |
| Asset Gallery | `1–7` или щелчок по вкладке выбирает категорию. `Tab` выбирает модель, `Enter` приближает, `Home` возвращает общий вид, `O` меняет LOD, `F3` скрывает панель. |
| Nature Prototype | `Tab` и `Shift+Tab` меняют контрольную камеру, `Home` возвращает обзор, `V` переключает растительность, `R` переключает воду. В заголовке окна отображаются FPS, время кадра, количество draw calls, видимых растений и чанков. |
| Region Review 1 | `M` открывает карту. `Tab` и `Shift+Tab` листают камеры. `1` — оба автомобильных моста, `2` — каскад и залив, `3` — подъезд на высокое плато. `Space` завершает маршрут, `F3` скрывает панель. |
| Контрольный массив каньона | `Tab` листает пять контрольных камер. `F4` переключает отображение кривой, сечений, границ модулей и коллизионных треугольников. |
| Environment Art | `Tab` выбирает один из девяти контрольных ракурсов. `V` переключает растительность, `C` включает поворот камеры с тачпада. |
| Рельеф и реки региона | `--terrain-review` открывает десять контрольных видов. `V` переключает растительность и её тени. `--bare-terrain` запускает сцену без растительности. |
| Скалы региона | `Tab` листает 25 ракурсов, `M` открывает план, `F4` показывает профили, коллизии и опору природных моделей. |

Для сравнения архитектурных пресетов запусти `./gradlew :lwjgl3:runBuildingArt`. [Игровые кадры и настройки](BUILDING_ART.md).

Building Kit Lab показывает три эталонных дома и полный модульный набор в отдельном режиме. [Команды, галерея и кадры](BUILDING_KIT.md)

Для технического редактора строительства запусти `./gradlew :lwjgl3:runBuildingCore`. [Команды, контрольные дома и замеры](BUILDING_SYSTEM.md).

## Контрольные кадры

```bash
./gradlew :core:auditLandscape :lwjgl3:captureTerrain :lwjgl3:captureTerrainBare
./gradlew :lwjgl3:captureGallery
./gradlew :lwjgl3:captureModels
./gradlew :lwjgl3:captureNature
./gradlew :core:auditRegion :lwjgl3:captureRegion :lwjgl3:verifyRegionRoutes
./gradlew :lwjgl3:captureForestStudy :lwjgl3:verifyForestWalk
./gradlew :core:auditCliff :lwjgl3:captureCliffStudy :lwjgl3:compareCliffStudy :lwjgl3:captureCliffDebug
./gradlew :lwjgl3:run --args='--scene=nature --view=road-bridge --quality=medium'
```

Кадры записываются в [game/captures](game/captures). [Текущий лес](docs/FOREST_SPACING_REVIEW.md) показывает обновлённую посадку, проход через ядро и карты плотности. [Region Review 1.1](docs/REGION_REVIEW_1_1.md) и [первая сборка](docs/REGION_REVIEW.md) сохраняют прежние ракурсы. [Лист просмотра моделей](docs/ASSET_REVIEW.md) содержит кадры игровой библиотеки. Настройки `low`, `medium` и `high` хранятся в [quality.json](core/src/main/resources/nature/quality.json).

Контрольный режим скал открывает природную террасу. Через `--cliff-preset` доступны ещё пять форм и первый контрольный массив `original`. [Команды, параметры и игровые кадры](docs/CLIFF_STUDY.md)

В основном регионе обработаны все скальные формы и хребты мастер-плана. Режим `--geology-review` открывает панораму, карту и контрольные ракурсы всего региона. `--geology-baseline` включает первоначальную геометрию для сравнения. [Карта размещения, кадры и аудит](docs/REGIONAL_CLIFFS.md)

В обзоре рельефа можно сравнить горные гребни, овраги, речные берега и скальные террасы с одинаковых камер. [Настройки, команды и парные кадры](docs/LANDSCAPE.md)

Три участка природного художественного окружения доступны в режиме `--environment-art`. [Игровые кадры, источники и сравнение](docs/ENVIRONMENT_ART.md)

## Документы

- [GDD](GDD.md) описывает игровой цикл и развитие.
- [ART_BIBLE](ART_BIBLE.md) задаёт художественное направление.
- [WORLD_DESIGN](WORLD_DESIGN.md) фиксирует чтение мастер-плана и композицию прототипа.
- [ARCHITECTURE](ARCHITECTURE.md) описывает модули, конфигурации и обработку моделей.
- [ASSET_LICENSES](ASSET_LICENSES.md) содержит источники и условия использования.
- [PERFORMANCE](PERFORMANCE.md) фиксирует измерения и условия прогонов.
- [ROADMAP](ROADMAP.md), [TASKS](TASKS.md) и [DECISIONS](DECISIONS.md) фиксируют этапы, статус и принятые решения.
