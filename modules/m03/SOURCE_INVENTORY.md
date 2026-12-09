# Ведомость входов М03 из WORK-192

ИСХОДНЫЙ СНИМОК: `b5d3e358bbdfdf8d23ec6ff724c0a22c63982081`. Отдельный М03 («Записать уже сделанную инъекцию») собирается командой `tools/build-work-entry.sh m03` без `WORK_ENTRY_BOUND_TRIAL`. Проверено 9 отслеживаемых Java-файлов и 1 исходный манифест. Хэши ниже обозначают Git-объекты исходников; это не хэши готовых APK и не подтверждение прав.

| Файл | Git blob SHA-1 |
| --- | --- |
| `contracts/src/main/java/org/glukopapa/v4/lite/contract/FactCodec.java` | `75bccecb4a0ccbf3513f9fe5bd36196eea44a659` |
| `contracts/src/main/java/org/glukopapa/v4/lite/contract/FactIntent.java` | `7b676b45a0a2c7dd508c055d321ec5891c6fe939` |
| `contracts/working/android/org/glukopapa/v4/lite/working/ExactDecimalField.java` | `aef1c6cd29a3cf6a0145c0787ab7beb116981f76` |
| `contracts/working/android/org/glukopapa/v4/lite/working/FactLocalTime.java` | `98b846a6562f90c7e076a0c2e966eb0102400b10` |
| `contracts/working/android/org/glukopapa/v4/lite/working/PrivateFactDraftFile.java` | `1211bd7f5849778b9d2dbff8625de8a64b262d08` |
| `contracts/working/android/org/glukopapa/v4/lite/working/WorkEntryActivity.java` | `6f15ffaa13ee3f909fce319c86cea21f98236038` |
| `contracts/working/android/org/glukopapa/v4/lite/working/WorkingFactProposalClient.java` | `2df9a238add64d71edfd328a6bc2a724db1bcaed` |
| `core/working/java/org/glukopapa/v4/lite/working/WorkingFactPayload.java` | `bb55056e845ec2167487177e1eaf2aac73f1ca53` |
| `modules/m03/working/AndroidManifest.xml` | `21def55bfb53b84fa677702cbf5aaff4c4ca7806` |
| `modules/m03/working/app/org/glukopapa/v4/lite/working/WorkInjectionEntryActivity.java` | `d569c31b49a8d30a71c99b6e231154d7f2dfc23a` |

`tools/build-work-entry.sh` этого снимка имеет Git blob `f46557285b64a2044fce1ea149cfb0332cb36c78`. Он дополнительно генерирует обычные `EntryAttemptPort.java` и `EntryCorePin.java`; первый направляет запросы только в рабочий порт, второй содержит публичный отпечаток сертификата CORE. В обычную сборку не входят `BoundFactClient.java`, испытательные метаданные, исходники частных доноров или исследовательские модели. JDK и Android SDK используются только как инструменты сборки; `android.jar` и ключи в APK не помещаются.

История V4: [добавление формы](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/2a9740ee53bc32cd392d86ab12b48604045fecd7), [выбор еды](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/851cda25b), [сохранение формы при повороте](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/d266778f6). [WORK-192, Android 16](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/actions/runs/48023271534) проверяет чистую техническую установку; общая проверка функций и выпуска этим не закрывается.

Для M03-03 ещё нужно подтвердить атрибуцию и объём прав по двум группам: исходники М03 и общий код учёта. История появления в V4 не равна правовому разрешению. Ведомость не утверждает работу с конкретными физическими ручками и не относится к расчёту доз.

## Дельта входов обычной сборки

На снимке `e28897815894897ec528b9193fee2aa1954a6c46` отслеживаемых входов М03 по-прежнему **10**, изменено **4**. Git blob актуального `tools/build-work-entry.sh`: `f46557285b64a2044fce1ea149cfb0332cb36c78`. Ведомость ниже не является новой APK-сборкой и не подтверждает юридические права.

| Изменённый вход | Текущий Git blob | Последнее изменение пути в V4 |
| --- | --- | --- |
| `contracts/working/android/org/glukopapa/v4/lite/working/PrivateFactDraftFile.java` | `586cc31ebe9c579deb3cd79d179aeeb57fcee8e4` | [Устаревшие подтверждения только для чтения](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/c0c015d8d96dea633e4de91c8f950acdf59be701) |
| `contracts/working/android/org/glukopapa/v4/lite/working/WorkEntryActivity.java` | `b64d752e2a9decd612be9e16a2f1e21777be2e50` | [Сохранение границы режимов подтверждения](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/41ab630ccc92919d816f08e800d79897ac9a1a59) |
| `contracts/working/android/org/glukopapa/v4/lite/working/WorkingFactProposalClient.java` | `e4c416c919f12575597ffc7641b41a451aaf9496` | [Без отката на старый порт подтверждений](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/41ab630ccc92919d816f08e800d79897ac9a1a59) |
| `modules/m03/working/app/org/glukopapa/v4/lite/working/WorkInjectionEntryActivity.java` | `578d7c199cf2b4966aa04a52f9f4235c04ed1892` | [Причины отказа при выборе связи с едой](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/5f68267e7b3eb4f02ef11fde8e1eaed0a5d34172) |

Среди изменённых файлов нет сторонних импортов вне SDK/JDK и внутренних пакетов V4; это не доказательство независимого происхождения. Для М03 остаются отдельные подтверждения права на код модуля и общий код учёта.
