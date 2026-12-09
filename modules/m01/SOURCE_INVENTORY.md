# Ведомость входов отдельного APK журнала М01

Снимок выданного WORK-197: `31b0f0e3b3056b087fc61a224bc7284eeea566ae`. Более новый снимок исходников с пометкой «Исправлено», без новой поставки: `49552f28015e21be0dc710b5ab3e589aadb43cbe`. Сборка отдельного М01: `tools/build-work-pair.sh ... m01`. Для обоих снимков это **5 отслеживаемых Java-файлов и один исходный манифест**. Git blob фиксирует версию файла, а не право его распространять.

| Вход относительно `modules/m01/working/` | Git blob WORK-197 | Git blob после пометки | Первое добавление этого пути в истории V4 |
| --- | --- | --- | --- |
| `AndroidManifest.xml` | `07b2a7386a813b43801a764fee73078dd9fda5e4` | тот же | `cf3dee1546f477535310d34c2d6e71ec0a7e4b40` |
| `android/org/glukopapa/v4/lite/m01/JournalLocalDay.java` | `cfeda6cdc8c2c9c28aec02bc7eb78f02e7f1441f` | тот же | `4316630711da69a6a045d2d5770fb5b59df360b1` |
| `android/org/glukopapa/v4/lite/m01/JournalPageFence.java` | `2301e1e69b5f27ca24ba4b95e257db8b95e80c7f` | тот же | `7cf68cba7d04f6144e87e0a1fdd940b0dd245cc5` |
| `android/org/glukopapa/v4/lite/m01/WorkingJournalActivity.java` | `2e6ac13a84a27308f04e89322baa20d36a1465fc` | `3b7cf37ac46ee54c661596714bc0cf2cbb18fedc` | `d36acd6d7e29c1f7d69fa0004f679d58e3af52ab` |
| `android/org/glukopapa/v4/lite/m01/WorkingJournalClient.java` | `e36698da5a212ae1efe7614c7c30805fec2f1c5b` | `b1496c1dd20ea6f231c7b1c485d4f27266ba23af` | `d36acd6d7e29c1f7d69fa0004f679d58e3af52ab` |
| `app/org/glukopapa/v4/lite/m01/WorkJournalActivity.java` | `a93cfb6fd559a12da30e0527d56d03cb1d45ebda` | тот же | `cf3dee1546f477535310d34c2d6e71ec0a7e4b40` |

Скрипт сборки в обоих снимках: Git blob `c292df96c601bcce2eed03d0cd52a3a162813032`. Он генерирует `WorkPairPins.java` с публичным отпечатком сертификата CORE; закрытый ключ не входит в состав APK. M01 использует Android SDK 35 как платформу компиляции и D8 из Build Tools 34.0.0. Android SDK целиком и сторонние JAR не упаковываются этими командами.

В бинарном **M01-Journal.apk из выданного WORK-197** проверен SHA-256 `c6f6978814b2116235fa96007a9ea0a8c8f56a5a246fda0a46771bf9a461820f`. Архив APK содержит бинарный манифест, таблицу ресурсов, один DEX и подпись; нет каталога assets, встроенного HTML, базы, отдельных JAR или нативных библиотек. Из 47 определений DEX 46 относятся к пакету М01, включая вложенные/синтетические классы и `WorkPairPins`. Единственное определение вне пакета — `com.android.tools.r8.RecordTag`: его происхождение из D8 независимо воспроизведено компиляцией простого синтетического Java record с теми же Build Tools, без кода проекта. Этот факт не устанавливает условия лицензии для распространения.

**Граница доказательства.** История Git показывает появление и изменения файлов в V4, но не устанавливает авторство или разрешение на распространение. В проверенной линии V4 не найден отдельный отслеживаемый LICENSE/NOTICE; в этих шести текущих файлах не найдено явных SPDX/копирайт-уведомлений. С частными кандидатами Q03/GFJournal эта ведомость не делает сравнения байтов и не разрешает перенос. Бинарная проверка относится к M01 из WORK-197, не ко всему CORE и не к будущему APK. Для M01-03 остаётся подтвердить правообладателя и условия распространения для группы исходников М01, а также зафиксировать основание для генерируемого компонента D8. Критерий не закрыт.

## Изменения входов после WORK-197

Сверка на `197b3cc7e4454327f691568868d347378c1e16d1`: штатный путь `modules/m01/working/` по-прежнему содержит 5 Java-файлов и манифест. Следующие три файла изменились, остальные три совпадают с WORK-197. Изолированные `WorkingJournalTimeline` и экран TEST не относятся к штатному входу М01.

| Файл | Git blob | Последнее изменение пути в V4 |
| --- | --- | --- |
| `JournalLocalDay.java` | `6aa3d07e6f9eb0a93405adc3c7d019846780b1ad` | [Переход локального дня](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/ebf9ad4d350d9ea64556445248b79bce8c2ea4cd) |
| `WorkingJournalActivity.java` | `3f9bb4819f9b041db850d4ba991a457538729bfe` | [Возврат к видимой записи](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/e1a97ae265c83c82c90dffda998307cb1981a1d9) |
| `WorkingJournalClient.java` | `054182a45bd5bb6baf2afa5960dc1d63ee82c858` | [Обновление по подтверждённому снимку](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/commit/eb5e0b1535d0b8f28e0d4c092d63d101e8a4c6bb) |

Это прослеживаемость изменений в V4, а не юридическое подтверждение. M01-03 остаётся открытым.
