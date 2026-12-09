# Ведомость входов обычной сборки М02

Проверенный исходный снимок: `b5d3e358bbdfdf8d23ec6ff724c0a22c63982081`. Область: отдельный APK М02 в обычном режиме, без `WORK_ENTRY_BOUND_TRIAL`. Хэши ниже указывают на исходные Git-объекты, не на готовый APK. Статус: фактическая ведомость для проверки происхождения; **не подтверждение прав и не разрешение на выпуск**.

Обычная команда `tools/build-work-entry.sh m02` собирает 16 отслеживаемых Java-файлов и один манифест. Локальный каталог ручного ввода запускается пустым; названия, состав и заявленный источник вводит пользователь. Указанный источник не верифицируется приложением. История реализации: [модель каталога](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/c10987b1209dd9cf2e02855986881d9fe4eaab07), [приватное SQLite-хранилище](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/c20e96b886a808df93ba9342ab54379bdc73c92f), [связь каталога с формой порции](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/748e45610c2d4119c164915ab4403e17d62d3d49). Это история добавления кода в V4; она сама по себе не устанавливает правообладателя.

### Код модуля и манифест

| Путь | Git blob SHA-1 |
| --- | --- |
| `modules/m02/catalog/src/main/java/org/glukopapa/v4/lite/plate/ManualCatalog.java` | `edf8ea62b90e3ad70e7e9dccce9b1fe5d2d8333d` |
| `modules/m02/domain/src/main/java/org/glukopapa/v4/lite/plate/PortionLedger.java` | `3ff4ca2d7e645d383009a1209e416a3e94452817` |
| `modules/m02/working/catalog/org/glukopapa/v4/lite/plate/PrivateManualCatalog.java` | `695250080e5ea9305e879347ad4cdeca71e9ba1c` |
| `modules/m02/working/app/org/glukopapa/v4/lite/working/CatalogPortion.java` | `cb583fda8396166136c5e1a4221d8629eef46630` |
| `modules/m02/working/app/org/glukopapa/v4/lite/working/ManualPlateDialog.java` | `00e4eda4262567345e33e73d70011c6b0586d670` |
| `modules/m02/working/app/org/glukopapa/v4/lite/working/MealPlanActivity.java` | `64bb22211dd92c51fe33652de31ed9c7ea75098c` |
| `modules/m02/working/app/org/glukopapa/v4/lite/working/PrivateMealPlan.java` | `f3c784b728dee45cd5eb83f467c6d8dc4a1af89b` |
| `modules/m02/working/app/org/glukopapa/v4/lite/working/WorkMealEntryActivity.java` | `112999d088f9317fac4f91d95fa1777077c11bd7` |
| `modules/m02/working/AndroidManifest.xml` | `f613f763d3c21fa6620f418d7da0cc0c5d214880` |

### Общие контракты и помощники

| Путь | Git blob SHA-1 |
| --- | --- |
| `contracts/src/main/java/org/glukopapa/v4/lite/contract/FactCodec.java` | `75bccecb4a0ccbf3513f9fe5bd36196eea44a659` |
| `contracts/src/main/java/org/glukopapa/v4/lite/contract/FactIntent.java` | `7b676b45a0a2c7dd508c055d321ec5891c6fe939` |
| `core/working/java/org/glukopapa/v4/lite/working/WorkingFactPayload.java` | `bb55056e845ec2167487177e1eaf2aac73f1ca53` |
| `contracts/working/android/org/glukopapa/v4/lite/working/ExactDecimalField.java` | `aef1c6cd29a3cf6a0145c0787ab7beb116981f76` |
| `contracts/working/android/org/glukopapa/v4/lite/working/FactLocalTime.java` | `98b846a6562f90c7e076a0c2e966eb0102400b10` |
| `contracts/working/android/org/glukopapa/v4/lite/working/PrivateFactDraftFile.java` | `1211bd7f5849778b9d2dbff8625de8a64b262d08` |
| `contracts/working/android/org/glukopapa/v4/lite/working/WorkEntryActivity.java` | `6f15ffaa13ee3f909fce319c86cea21f98236038` |
| `contracts/working/android/org/glukopapa/v4/lite/working/WorkingFactProposalClient.java` | `2df9a238add64d71edfd328a6bc2a724db1bcaed` |

`BoundFactClient` исключён из входов обычного APK, испытательные метаданные и доступ к испытательному провайдеру не добавляются. Сборка генерирует обычный `EntryAttemptPort.java`, `EntryCorePin.java` из открытого отпечатка сертификата CORE, метаданные версии, бинарный манифест и DEX. Это точный профиль М02 в WORK-192. Закрытые ключи и Android platform `android.jar` не включаются; JDK и Android SDK используются при сборке.

В сборку самостоятельного М02 не входят сторонняя база продуктов, предзаполненная БД, архивные HTML, донорские файлы Q04/Q17 и исследовательские модули. Эта ведомость не разрешает их добавление. Для M02-03 отдельно нужно подтвердить атрибуцию и объём прав по перечисленным группам либо документировать допустимое независимое происхождение для точной сборки.

## Дельта входов обычной сборки

На снимке `e28897815894897ec528b9193fee2aa1954a6c46` отслеживаемых входов М02 по-прежнему **17**, изменено **6**. Git blob актуального `tools/build-work-entry.sh`: `f46557285b64a2044fce1ea149cfb0332cb36c78`. Ведомость ниже не является новой APK-сборкой и не подтверждает юридические права.

| Изменённый вход | Текущий Git blob | Последнее изменение пути в V4 |
| --- | --- | --- |
| `modules/m02/working/app/org/glukopapa/v4/lite/working/ManualPlateDialog.java` | `f172ef1fac67894098e33dffa621bc067ced0fde` | [Ручной состав без повторного ввода](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/1b32b2b1474542aa4aefdc78e0d23024c7e5f3fb) |
| `modules/m02/working/app/org/glukopapa/v4/lite/working/WorkMealEntryActivity.java` | `532318d1289d378fe44c0adaa5ff83c4048a8f51` | [Черновик и время при добавлении из каталога](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/73580265cbd4ebb1d27a9ce7d2a25a3a2d9c0f69) |
| `modules/m02/working/AndroidManifest.xml` | `38ae7c419e976729afd8901fc983df93f9231ea4` | [Восстановление формы плана после поворота](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/4bf6274396c6b3de4f4edc74162fff09d3293b05) |
| `contracts/working/android/org/glukopapa/v4/lite/working/PrivateFactDraftFile.java` | `586cc31ebe9c579deb3cd79d179aeeb57fcee8e4` | [Устаревшие подтверждения только для чтения](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/c0c015d8d96dea633e4de91c8f950acdf59be701) |
| `contracts/working/android/org/glukopapa/v4/lite/working/WorkEntryActivity.java` | `b64d752e2a9decd612be9e16a2f1e21777be2e50` | [Сохранение границы режимов подтверждения](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/41ab630ccc92919d816f08e800d79897ac9a1a59) |
| `contracts/working/android/org/glukopapa/v4/lite/working/WorkingFactProposalClient.java` | `e4c416c919f12575597ffc7641b41a451aaf9496` | [Без отката на старый порт подтверждений](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/41ab630ccc92919d816f08e800d79897ac9a1a59) |

Среди изменённых файлов нет сторонних импортов вне SDK/JDK и внутренних пакетов V4; это не доказательство независимого происхождения. Для М02 остаются отдельные подтверждения права на код модуля и общий код учёта. Состав входов по-прежнему не включает внешнюю базу продуктов.
