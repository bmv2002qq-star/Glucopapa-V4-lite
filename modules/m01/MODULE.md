# M01 — Журнал

Путь: `modules/m01/`. Общие правила: [REGULATION.md](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/blob/main/REGULATION.md).

Входы: Нормализованные факты, версии, страницы, качество.

Выходы: Проекция, суммы и запрос исправления.

Исходный аудит: Q03/GFJournal; выявлены две нормализации, несовпадение качества и лимит выборки.

## Критерии готовности

- [x] M01-01 — Определить назначение, границы, входы и выходы — доказательство: разделы 3–6 REGULATION.md, первичный аудит V3.
- [x] M01-02 — Провести первичный статический аудит входов и зафиксировать разрывы — доказательство: разделы 3–6 REGULATION.md, первичный аудит V3.
- [ ] M01-03 — Подтвердить точные доноры и права либо независимую реализацию
- [ ] M01-04 — Зафиксировать API чтения и исправлений
- [ ] M01-05 — Реализовать единую проекцию и обработку качества
- [ ] M01-06 — Реализовать период, страницы, суммы без двойного учёта
- [ ] M01-07 — Реализовать UI и запрос исправления
- [ ] M01-08 — Пройти TC-JOURNAL: проекция, суммы, страницы
- [ ] M01-09 — Пройти негативные тесты версии, качества и дублей
- [ ] M01-10 — Собрать и проверить запуск APK М01

## История
- 05.12.2026, G0-001b: исходная оценка 2/10 (20% контрольных критериев); завершено только определение задачи и первичный аудит, код и тесты V4 отсутствуют. Дальше: Подтвердить точные доноры и права либо независимую реализацию.

- 05.12.2026: G0 исходники стенда созданы (20 файлов, commit `62472a53b536ffcb0da0933d68255da8f9045d1b`); исправлен bootstrap SDK и callback API 31–32 (`1cc98cb1b3c23bae03619e453b3fd94ad2436018`). Первый CI FAIL до компиляции; повторный run 47523172396: in_progress. Полноценные критерии модуля и интеграции не закрыты; результаты ещё не подтверждены. Создан отдельный пробный APK-проект чтения маркера, не полноценный журнал.

- 05.12.2026, G0-003: исторический стенд API 31 PASS (run 47523172396); регулярные испытания теперь только API 36, minSdk 34. Совместимость API 34/35 пока не подтверждена. Целевой повтор ещё не выполнен; полный критерий не закрыт.

- 05.12.2026, G0-002: проект общего API опубликован и проверен повторным чтением: docs/API_V1.md, commit `55eee218618dad630a44854db6394f9dd438e95b`. Описаны полномочия, снимки, факты, порты, результат модели и условия приёмки. Машиночитаемая схема и тесты ещё не выполнены. API 36: сборка A/B и KVM PASS, эмуляторный тест IN_PROGRESS (run 47523845542).

- 05.12.2026: G0-001, API 36 PASS, run 47523845542, job 145685825986, code c1f667a20aec0c8a6bf96c9983b041d5714061f2. A→B через adb, SQLite marker unchanged, CORE not updated, shell denied; artifact 15934011968. Файловый установщик, отключение, несовместимость и рабочие медицинские функции не проверены.

- 05.12.2026: G0-004 PASS, API 36 run 47530767103, job 145707238099, SHA 6df11c055a96b43562b3d601753c06cfd78ee191, artifact 15937361003. ArchiveGate 5/5, A/B marker unchanged. G0-005: добавлены проверки чужой подписи, отключения/повторного включения через registry, запрета доступа при несовместимом API после прямой установки. CI новых проверок не подтверждён; полный SAF/PackageInstaller и UI не проверены. 15/80 = 18,75%; новых закрытых критериев нет.

- 05.12.2026: G0-005 PASS (API 36 run 47537233972, job 145727270033, artifact 15940625002). INT-04 закрыт: отказ несовместимому APK, отключение и повторное включение подтверждены. INT-02 открыт (нет отдельного IPC-теста чужого APK). G0-006: добавлен отдельный сценарий SAF/PackageInstaller с системным подтверждением; CI NOT_RUN на момент записи. Итог 16/80 = 20%, +1,25 п.п.; интеграция 2/10.

- 05.12.2026, G0-007: частичная машиночитаемая схема и тесты формата/статических портов; фактический IPC API v1 и DTO не завершены. Критерий API открыт.

- 05.12.2026, G0-006 PASS: Android 16 run 47541220189, job 145739694864, code c274703515c72ef81b0bbd30567c911aedb26d31, artifact 15940839507. Реальный SAF и системное подтверждение установили М01 v2; повторное чтение маркера и сравнение CORE успешны. INT-03 ранее закрыт, новых баллов нет. G0-007 FAIL: run 47541517934, job 145740605846, 9/10 групп, test_utc — отсутствующая обязательная проверка календарной корректности при базовой установке jsonschema. Исправление: явный UTC format checker без необязательных зависимостей, календарная проверка, точное сравнение до наносекунд, полная матрица допустимых/запрещённых портов. Проектный формат UTC: YYYY-MM-DDTHH:mm:ss[.1–9 цифр]Z, без leap second. Повтор CI ожидается; M00-04/M01-04 открыты. 16/80 = 20%, прирост 0 п.п.

- 05.12.2026, G0-007a: PASS, run 47541851776, job 145741654624, SHA c928c14c09ba539bce333efc52c1eb20378ab107. Все 12/12 групп тестов частичной схемы прошли. Полный API/IPC ещё не реализован; M00-04/M01-04 открыты. 16/80 = 20%, без прироста.

- 05.12.2026, G0-008: расширена схема RegistryEntry, MealPlan, FactEnvelope и payload CGM/MEAL/INJECTION, Correction, Receipt; добавлены 7 групп синтетических проверок. Только формат: авторизация, SQLite, идемпотентность и проверка источника ещё не реализованы. CI ожидается; 16/80 = 20%, без прироста.

- 05.12.2026, G0-008 PASS: run 47542392029, job 145743374721, SHA 9fcb4197f91f45b178efb72c8a089be34d239c13; 19/19 групп тестов схемы. Полный контракт, типизированные клиенты, SQLite и runtime-авторизация ещё открыты. G0-009 run 47542516901 IN_PROGRESS, SHA 08f18c38138d4ed27c645e56869c6d45d614a9df. 16/80 = 20%; интеграция 2/10. Далее: контракт ModelResult, реестр и проверка свежести результатов, затем подтверждение IPC; не повторять успешный G0-008 без изменения входов.

- 05.12.2026, G0-009 PASS: run 47542516901, job 145743745918, SHA 08f18c38138d4ed27c645e56869c6d45d614a9df, artifact 15941394591. Доверенный М01 получил маркер до/после, чужой сертификат получил SecurityException на реальном IPC, маркер не выдан; CORE сохранён. INT-02 закрыт на синтетическом стенде. 17/80 = 21,25%, +1,25 п.п.; интеграция 3/10. Рабочий API и данные ещё не испытаны.

- 05.12.2026, G0-012: опубликованы JournalQuery/PageRequest/JournalPage/ChangesRequest/ChangesPage/ReceiptLookup, 3 группы тестов формата и локальных инвариантов. Полуоткрытый период [start,end), порядок UTC/factId, размер 1..500, явная полнота, ревизии изменений. Это проектный формат: выборка на сервере, привязка непрозрачного курсора к identity/запросу/снимку, проверки stale и атомарность SQLite ещё не реализованы. CI ожидается; 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-012 PASS: run 47544729162, job 145750685184, SHA 6ef0bb48b8f26d6425ffc00febf9039682c362fd. 26/26 групп проверки схемы, 29/29 Java metadata. Android regression G0-011 PASS, artifact 15942736138. API чтения остаётся проектом до реализации IPC, SQLite и серверных курсоров. 17/80 = 21,25%, интеграция 3/10; новых закрытых критериев нет.

- 05.12.2026, G0-013: исправлены два дефекта проекта API: selectionComplete отделён от transferComplete, изменения используют (revision, ordinal), checkpoint только по завершённой цепочке. Добавлены негативные и позитивные сценарии. CI ожидается. 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026: G0-013 PASS, run 47546126249, job 145755029211, SHA e3cf690e69167156bb1dc611c228ce9d48211663: 26/26 групп схемы, 29/29 Java. G0-014 PASS, run 47546234544, job 145755369470, SHA f1ba10816b5721e1b00a6cef723f30e4fc7dc227: 8/8 SQLite reference tests. Доказан изолированный механизм транзакции на временной SQLite, не рабочая Android DB, не реальный restore. Ни один локальный критерий ещё не выполнен целиком. 17/80 = 21,25%, интеграция 3/10. Далее: нативное изолированное хранилище Android CORE, доверенный контекст владельца/профиля, проверка отката и квитанции в Android; затем защищённое чтение и курсоры. V3 не изменялась, прототип не содержит донорского кода.

- 05.12.2026: G0-015 CI run 47546798002, job 145757114930, SHA 76b99c329dd374aa737bbced6583ae5861d09536 — сборка IN_PROGRESS. Параллельный read-only аудит происхождения 10 кандидатов CORE/Журнал: 9 точных совпадений в ведомостях, но публичное распространение не разрешено; 1 не совпал по blob. V4 сейчас публичный. Вывод: не переносить эти исходники; продолжить самостоятельную реализацию, сохранить требования и независимые тесты. Закрытые данные не опубликованы, V3 не менялась. 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-016/017: добавлены нативная scoped выборка изменений, непрозрачные ограниченные по TTL одноразовые курсоры, проверка UID/scope/generation/epoch/revision, 501 запись и негативные сценарии; отдельный эксперимент аварийной гибели процесса до/после COMMIT, восстановление по тому же ID. Caller — синтетическая внутренняя identity, не реальная IPC авторизация. Вся оснастка debug/androidTest, данных реальных нет. CI ожидается; 17/80 = 21,25%.

- 05.12.2026, G0-019: добавлен самостоятельный Java слой М01 JournalProjection с атомарной сменой проекции после полной цепочки, версионным контролем, сбросом при смене профиля, stale при ошибке, лимитами и тестами. Входы пока абстрактные метаданные фактов, без медицинского payload; подключение к APK/IPC и полного снимка отдельно. CI ожидается; 17/80 = 21,25%.

- 05.12.2026: G0-016/017 PASS, Android API 36 run 47547801738, job 145760296200, SHA f1b8500c57cd9c00cdca6c769a4bbda09e458478, artifact 15944197945. 501 scoped records, cursor identity/expiry/stale/epoch; реальная гибель процесса до/после COMMIT, устойчивая квитанция и отсутствие дублей, регрессия обновления PASS. G0-018 PASS 6/6 restore reference; G0-019 PASS 23/23 JournalProjection; G0-020 PASS 266/266 Java policy (run 47548243415, job 145761705563, SHA 1cf863369074fad13b503cdfe658a7de3df241ea). Все пакеты синтетические/частичные, рабочий API не завершён. 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-022/023: debug-only read provider и M01 JournalIpcClient подключены к отдельным APK. Фиксированный синтетический scope, реальная identity, registry generation и install key, 3 страницы на 501 запись, запрет чужого владельца/профиля, повторного курсора, отключённого и чужого подписанта, удаление тестовой БД. Seed только androidTest; release provider отсутствует. Проекция пока metadata-only, без рабочего журнала, медицинских фактов и полноценного снимка/restore. CI ожидается; 17/80 = 21,25%.

- 05.12.2026, G0-024: самостоятельный JournalReport: исторические суммы известных записей BigDecimal, unknown отдельно, быстрый/базальный учёт раздельно, CGM без повторной нормализации, качество/свежесть, UTC-период с DST, контроль дубликатов/профиля, 2501 запись без потолка 2000. Не подключён к APK, входы синтетические, это учёт записанных фактов, не рекомендации. CI ожидается.

- 05.12.2026: G0-021 PASS Android API36, run 47548467267, job 145762404853, artifact 15944598555. G0-022/023 Android CI run 47549289421, job 145765020451 IN_PROGRESS; SHA a3a63927ca21470b71bc1842b4d8b2c1cf4dfd32, реальные синтетические страницы/М01, итог пока не доказан. G0-024 PASS 21/21 JournalReport, run 47549442041, job 145765501946, SHA 6ff96f047459d740561d1380b45b63e187d60b3a. G0-025 PASS 21/21 PortionLedger, run 47549579341, job 145765937273, SHA 984a9bfce5cda00941b63850f2d23a67cb1cf9e1. Два независимых Java слоя ещё не включены в рабочие APK; реальные каталоги, полный IPC/CGM и медицинские факты не подключены. 17/80 = 21,25%, интеграция 3/10; критерии не закрыты частичными тестами.

- 05.12.2026, G0-026/027: Java FactIntent и InjectionRecord для учёта уже совершённого факта, immutable ID/digest, явное подтверждение, переход UNKNOWN_OUTCOME к сверке квитанции, проверка профиля/эпохи/владельца, отдельные классы записи и явная связь. Не дозирование, не рабочая запись, не сохранение намерения на диск. CI ожидается; изменение contracts также запускает Android G0. G0-022/023 Android PASS, artifact 15945645275. 17/80 = 21,25%.

- 05.12.2026, G0-028: исправлена неутверждённая схема MealPlan/MealPayload: 1..500 отдельных позиций с единицами, источником/версией и rowId; агрегаты точные при полном знании, иначе null (известный subtotal остаётся представлением, не полной суммой). Проверки уникальности, суммы Decimal, вложенного факта/коррекции/журнала, старого формата. Это ломающая правка проекта до фиксации API, без миграции пользовательской БД; реальные каталог/IPC ещё не подключены. CI ожидается.

- 05.12.2026: G0-022/023 PASS Android API36, 501 синтетическая запись, artifact 15945645275. G0-026/027 PASS 30/30 FactIntent, run 47549950547, job 145767106084. G0-028 PASS 27/27 schema, run 47550093415, job 145767562275. G0-029 PASS 28/28 schema и 29/29 Java, run 47550252787, job 145768059583, SHA 2e7f81ecd0ba8165a733c0339721a7ecdf836570. Android regression run 47549950526, job 145767106323: in_progress / ожидается. Все работы пока частичные, рабочий write IPC, persist намерений, полный журнал и реальный CGM не подключены. Отдельная квитанция коррекции от M01 ещё не закреплена. 17/80 = 21,25%; интеграция 3/10. Клинический допуск отсутствует.

- 05.12.2026, G0-034: отдельный Correction/CorrectionReceipt, actor ≠ owner, epoch и optimistic version, VOID сохраняет payload/время, replacement требует явный ввод, lookup различает тип операции. Внешняя коррекция CGM консервативно отложена до отдельной проверки, исходные измерения не переписывать. Схема и тесты, runtime correction не реализована. CI ожидается.

- 05.12.2026: G0-030/031 PASS FactCodec 17/17 + FactIntent 31/31, run 47551006021 job 145770482794, SHA 6e09628009047dc1d6055124fe6609f0db2e4d10; PortionLedger 21/21 (47551006050/145770482950). G0-032 PASS IntentStore 22/22, 47551227616/145771148737, SHA e7b88017d0d3a60a7f0e150f20fa6f959a221e5f. G0-033 PASS FactService 21/21, 47551393352/145771676897, SHA 6baaf0560b9ab50b1e4dfac7faca2b3e74dc9741. G0-034 PASS schema 29/29 + Java ResultStamp 29/29, 47551579284/145772258449, SHA f27527bc18b6db29af5c682219c69b04aafe1552. Android G0 regression PASS, 47551006070/145770483336, artifact 15945159861. Все запущенные CI завершены. Новые storage/service испытаны на JVM с synthetic data/fake Store; не подключены к Android write IPC. Нет фактических CGM/рабочих записей; correction runtime и независимый клинический допуск отсутствуют. 17/80=21,25%, интеграция 3/10; прирост 0 п.п.

- 05.12.2026, G0-045: staged TypedJournalProvider/Client/Proof prepared, read-only fixed scope M01, single transaction snapshot, explicit NOT_PROVEN, partial meal nutrients remain unknown, exact typed IDs/link and historical totals, max500 fail-closed. Staged code not built or published as tested; sourceSet and CI wiring after active G0 completes. 17/80=21,25%.

- 05.12.2026, G0-046: G0-045 staged reader wired to debug/AndroidTest after previous Android regression 47553852930 PASS. New G0-new-apps builds 4 APKs from one SHA, reads exactly the two linked records into M01 Report, checks unknown total, revision, IDs, linkage, writer denial and M02/M03 reader denial. Scope is bounded synthetic snapshot only, full journal pagination/CGM/correction still open. CI pending; no progress criteria closed.

- 05.12.2026: G0-038 PASS native typed SQLite API36 47552488522/145775124969, artifact 15946522205. G0-040/041/042 PASS real synthetic M02/M03 IPC, linked facts, durable receipt reconciliation, wrong port/profile and malformed request denied, disabled/foreign signer denied, cleanup; run 47553852881/job 145779396414, artifact 15946419958, SHA fb30d28d0ae646328abf20d99fc86be65b7e5cc4. Regression 47553852930/145779396645 PASS. G0-043 PASS CgmIntake 20/20 (47554028414/145780006325); G0-044 PASS XdripSgvAdapter 15/15 + CgmIntake 20/20 (47554203217/145780582162), SHA 611b7009a547540e00339b34212a32e4a2c7305a. Web Service protocol source docs verified, no actual HTTP client or physical xDrip, normalization divisor engineering convention pending compatibility proof. G0-045/046: typed snapshot and journal report adapter connected, SHA 92c3625b7b0bc122a36ec4f1374fd20e9152a257; new 4-APK run 47554527430 and regression 47554527415 pending; no PASS claim. 17/80=21,25%, integration 3/10; no full criteria closed. All new write/read fixtures debug-only; no real medical data or clinical dose calculations. Next: confirm typed journal and regressions; implement actual bounded local HTTP read + verified ContentProvider adapter only after authoritative API discovery, then persistent CGM storage, source and settings UI; continue correction runtime and real UI M02/M03. No clinical recommendation or permission to use test APKs for care.

- 05.12.2026 G0-052: independent SQLite typed correction migration reference, reads exact v1 Java CREATE TABLE definitions; immutable base fact/creation receipt, append-only history, head and separate correction receipt, actor/owner, epoch/version, request collision, rollback and preserve payload on VOID, scoped lookup. Conservative reference disallows resurrecting a VOIDED fact and new links to VOIDED meals; final runtime behavior requires explicit review. Reverse create collision check and production canonical correction digest remain for Android adapter. No actual migration executed on Android or real data. CI pending.
