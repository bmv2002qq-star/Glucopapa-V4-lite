# Ведомость фактических входов CORE WORK-197

**Что проверено:** функциональный CORE V2 из уже выданного комплекта WORK-197, чистый Android 16; исходный снимок `31b0f0e3b3056b087fc61a224bc7284eeea566ae`, скрипт `tools/build-work-pair.sh` Git blob `c292df96c601bcce2eed03d0cd52a3a162813032`. [Прогон чистой установки](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/48057508623/job/147446726997), ZIP SHA-256 `adf0d67866a28fbc51fdcb090f4680e2f705ead63ce28207fc68d79bd9c6d212`, CORE.apk SHA-256 `979e514a05e42b0acfda2aebe69ddfd42b360d8504cc26e32cd2345cc40be152`.

[Точный перечень входов и Git blob](WORK_197_SOURCE_INPUTS.tsv) содержит **54 отслеживаемых файла: 51 Java, исходный манифест и два SQL-файла**. Это те входы, которые выбрала ветка функционального CORE: в копии сценария зафиксированы аргументы непосредственно перед компиляцией. Повторно APK не собирали, подлинные ключи не использовали.

| Группа Java | Число файлов |
| --- | ---: |
| Контракты фактов и правила доступа | 3 |
| Источник xDrip и типы CGM для технической проверки | 6 |
| Хранилище, журнал и IPC | 18 |
| Экраны и провайдеры CORE | 13 |
| Поправки: кодек, миграция, просмотр и запись | 8 |
| Дополнительные части только функционального CORE | 3 |

Сборщик дополнительно создаёт `WorkCorePeripheralMode.java`, `WorkXdripPin.java`, `WorkPairPins.java`, `WorkBuildFeatures.java`, `WorkLedgerMode.java`, `WorkCoreV2DetailsActivity.java` и производный манифест. Ключи подписи не входят в APK. Публичные отпечатки сертификатов и параметры сборки генерируются отдельно; выданный CORE не настроен на xDrip.

**Проверка уже выданного файла:** один DEX, 347 определений. Все имена верхнего уровня внутри пакета проекта сопоставлены с указанными Java-входами или генерацией сборщика. Единственное определение вне пакета проекта — `com.android.tools.r8.RecordTag`; это генерация D8, отдельно воспроизведённая на простом Java record при [проверке М01](../modules/m01/SOURCE_INVENTORY.md). Помимо манифеста, таблицы ресурсов, DEX и подписи, в архиве только два SQL-файла: `v4-working-ledger-v1.sql` и `v4-correction-migrate-v1-v2.sql`. Они побайтно совпали с указанными исходниками. Они нужны для инициализации свежей схемы, не доказывают разрешение обновить установленную базу. Не обнаружено отдельных архивов доноров, HTML, JAR, нативных библиотек или данных испытаний. В проверенных DEX и манифесте нет старого импорта/восстановления и внешнего испытательного порта квитанций.

**Граница:** ведомость относится к одному выданному APK. К снапшоту `00363e16d2c4ac66e5c2b4d3cade3374248c1002` изменились три его отслеживаемых входа журнала (`WorkJournalProvider.java`, `WorkingJournalContentPort.java` и `WorkingJournalPort.java`) из-за пометки поправок, ведомость двоичной сверки на них не распространяется. В проверенной публичной линии нет отдельного LICENSE/NOTICE; список Git-объектов не подтверждает авторство или разрешение распространения. Для M00-03 открыты основания использования исходников CORE, общих контрактов и кода, сгенерированного инструментами сборки. Частные материалы V3 не публиковались и не использовались в этом извлечении перечня. Готовность, импорт, реальный xDrip и клинические функции эта проверка не подтверждает.

## Дельта штатных входов CORE

Снимок `e28897815894897ec528b9193fee2aa1954a6c46`, обычный функциональный режим (не защищённый испытательный режим): относительно WORK-197 **54 → 60** отслеживаемых входов, добавлено **6**, изменено **16**. Проверялся выбор исходников штатным сборщиком, не новый бинарный комплект.

| Новый вход CORE | Текущий Git blob | Ввод пути в истории V4 |
| --- | --- | --- |
| `core/working/app/org/glukopapa/v4/lite/working/WorkArchiveFileReview.java` | `c1591facd25b7d00e1ecde27514d361064ac263a` | [`80cf93e`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/80cf93ed87eafcbf50c071dabb9d34500c4d7b39) |
| `core/working/app/org/glukopapa/v4/lite/working/WorkOwnerParameterNotes.java` | `f70d378e8802b64daffd7d5889357ea38b83458a` | [`cbb38be`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/cbb38bebb44fd3f3ecab8e8426df25cbe4fff6be) |
| `core/working/app/org/glukopapa/v4/lite/working/WorkWebHistoryArchive.java` | `940ea557bb58f59ffcc43f1c9e2c601bb8702a61` | [`a78694b`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/a78694be0b1a01b7201760cf222696b3b97d10f7) |
| `core/working/app/org/glukopapa/v4/lite/working/WorkWebHistoryPlot.java` | `bb92b3e23e9d954e1d1f029de4014e2dfc7fc201` | [`fa83629`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/fa83629e39821595737c40b60985dffbb83f5778) |
| `core/working/functional/org/glukopapa/v4/lite/working/WorkReadOnlyModuleCheck.java` | `48080aa24456b61ed432d204465b13028f141455` | [`e0bd854`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/e0bd854e0a7cf57f0ccf8a7086d710b483462751) |
| `core/working/res/xml/local_xdrip_network.xml` | `f3c720a96ce34945f3ce88917df14cf63867f7a8` | [`233cd8d`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/233cd8d920816cd4d16a0c6221ad92ee00f6c18a) |

| Изменённый вход (ключевые границы) | Текущий Git blob | Изменение в V4 |
| --- | --- | --- |
| `core/working/app/org/glukopapa/v4/lite/working/WorkSourceStatusActivity.java` | `9220aacf44041df56ccbec7db8821a302abe3446` | [`2b9c764`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/2b9c764) |
| `core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/XdripHttpReader.java` | `02da2a375c10526ecabff27802e6258e8c6931dd` | [`261861c`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/261861c) |
| `core/cgm/src/main/java/org/glukopapa/v4/lite/cgm/XdripSgvAdapter.java` | `a65d9f8a8b972e0499441be2de2c93f6f16f4dc9` | [`5c5dd86`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/5c5dd86) |
| `core/source/android/org/glukopapa/v4/lite/source/AndroidXdripPort.java` | `7361b05371d5547f68ffcc1e3e1f611fca1a1319` | [`837c339`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/837c339) |
| `core/source/src/main/java/org/glukopapa/v4/lite/source/XdripDisplayContract.java` | `167aa8fba197d6956fdad615375c0bc5e825478a` | [`558ebb6`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/558ebb6) |
| `core/working/functional/org/glukopapa/v4/lite/working/WorkFunctionalExportActivity.java` | `268f6bf204ae74b0aa81df9b7a3c29712eb9eaa8` | [`171fff0`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/171fff0) |
| `core/working/app/org/glukopapa/v4/lite/working/WorkingOwnerState.java` | `694bb9ddc052f0a288af4d0a951c096d440f0c67` | [`739954e`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/739954e) |
| `core/working/AndroidManifest.xml` | `64d42a3eb389c207b8b49f24595bbd28ac8987c9` | [`5c9d215`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/5c9d215) |
| `tools/build-work-pair.sh` | `b25d231a31859a367379a0f1a33b52ec7f8ef0c9` | [`0b6e7fe`](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/0b6e7fe) |

В проверенной дельте значимые зависимости ограничены Android SDK, JDK и внутренним кодом V4. Схема двух каналов xDrip восходит по поведению к V1/V2; это не доказательство прав на выражение кода доноров. Локальный отчёт веб-службы не является доверенной рабочей историей, а изолированная шкала М01 и защищённый порт восстановления не входы штатного CORE. Для M00-03 остаются подтверждение независимого происхождения или прав на точный набор штатных файлов и общих контрактов, а также проверка условий распространения включаемых компонентов сборки. Новая сборка не заменяет эти подтверждения.
