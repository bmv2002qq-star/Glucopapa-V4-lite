# M00 — CORE

Путь: `core/`. Общие правила: [REGULATION.md](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/blob/main/REGULATION.md).

Входы: CGM xDrip+, настройки, подтверждённые команды.

Выходы: SQLite, снимки, квитанции, график, API и менеджер модулей.

Исходный аудит: Q00–Q03/Q09–Q11; аудит выявил неполноту истории и несовпадение качества CGM. Достоверность реального источника ещё не подтверждена.

## Критерии готовности

- [x] M00-01 — Определить назначение, границы, входы и выходы — доказательство: разделы 3–6 REGULATION.md, первичный аудит V3.
- [x] M00-02 — Провести первичный статический аудит входов и зафиксировать разрывы — доказательство: разделы 3–6 REGULATION.md, первичный аудит V3.
- [ ] M00-03 — Проверить точные доноры и права либо реализовать самостоятельно
- [ ] M00-04 — Зафиксировать API, registry, единицы и права в схеме
- [ ] M00-05 — Реализовать хранение, ревизии, квитанции, коррекции и backup
- [ ] M00-06 — Реализовать CGM, настройки, нормализацию и график
- [ ] M00-07 — Реализовать IPC, менеджер и верификацию обновления
- [ ] M00-08 — Пройти локальные TC-CORE: транзакции, CGM, права, restore
- [ ] M00-09 — Пройти локальные TC-UPD: подпись и совместимость, негативные случаи
- [ ] M00-10 — Собрать и проверить запуск отдельного APK CORE

## История
- 05.12.2026, G0-001b: исходная оценка 2/10 (20% контрольных критериев); завершено только определение задачи и первичный аудит, код и тесты V4 отсутствуют. Дальше: Проверить точные доноры и права либо реализовать самостоятельно.

- 05.12.2026: G0 исходники стенда созданы (20 файлов, commit `62472a53b536ffcb0da0933d68255da8f9045d1b`); исправлен bootstrap SDK и callback API 31–32 (`1cc98cb1b3c23bae03619e453b3fd94ad2436018`). Первый CI FAIL до компиляции; повторный run 47523172396: in_progress. Полноценные критерии модуля и интеграции не закрыты; результаты ещё не подтверждены. М00-07 частично: тестовый IPC, менеджер и SQLite-маркер; полный API, рабочее хранилище и негативные тесты не завершены.

- 05.12.2026, G0-003: исторический стенд API 31 PASS (run 47523172396); регулярные испытания теперь только API 36, minSdk 34. Совместимость API 34/35 пока не подтверждена. Целевой повтор ещё не выполнен; полный критерий не закрыт.

- 05.12.2026, G0-002: проект общего API опубликован и проверен повторным чтением: docs/API_V1.md, commit `55eee218618dad630a44854db6394f9dd438e95b`. Описаны полномочия, снимки, факты, порты, результат модели и условия приёмки. Машиночитаемая схема и тесты ещё не выполнены. API 36: сборка A/B и KVM PASS, эмуляторный тест IN_PROGRESS (run 47523845542).

- 05.12.2026: G0-001, API 36 PASS, run 47523845542, job 145685825986, code c1f667a20aec0c8a6bf96c9983b041d5714061f2. A→B через adb, SQLite marker unchanged, CORE not updated, shell denied; artifact 15934011968. Файловый установщик, отключение, несовместимость и рабочие медицинские функции не проверены.

- 05.12.2026: G0-004 PASS, API 36 run 47530767103, job 145707238099, SHA 6df11c055a96b43562b3d601753c06cfd78ee191, artifact 15937361003. ArchiveGate 5/5, A/B marker unchanged. G0-005: добавлены проверки чужой подписи, отключения/повторного включения через registry, запрета доступа при несовместимом API после прямой установки. CI новых проверок не подтверждён; полный SAF/PackageInstaller и UI не проверены. 15/80 = 18,75%; новых закрытых критериев нет.

- 05.12.2026: G0-005 PASS (API 36 run 47537233972, job 145727270033, artifact 15940625002). INT-04 закрыт: отказ несовместимому APK, отключение и повторное включение подтверждены. INT-02 открыт (нет отдельного IPC-теста чужого APK). G0-006: добавлен отдельный сценарий SAF/PackageInstaller с системным подтверждением; CI NOT_RUN на момент записи. Итог 16/80 = 20%, +1,25 п.п.; интеграция 2/10.

- 05.12.2026, G0-007: частичная машиночитаемая схема и тесты формата/статических портов; фактический IPC API v1 и DTO не завершены. Критерий API открыт.

- 05.12.2026, G0-006 PASS: Android 16 run 47541220189, job 145739694864, code c274703515c72ef81b0bbd30567c911aedb26d31, artifact 15940839507. Реальный SAF и системное подтверждение установили М01 v2; повторное чтение маркера и сравнение CORE успешны. INT-03 ранее закрыт, новых баллов нет. G0-007 FAIL: run 47541517934, job 145740605846, 9/10 групп, test_utc — отсутствующая обязательная проверка календарной корректности при базовой установке jsonschema. Исправление: явный UTC format checker без необязательных зависимостей, календарная проверка, точное сравнение до наносекунд, полная матрица допустимых/запрещённых портов. Проектный формат UTC: YYYY-MM-DDTHH:mm:ss[.1–9 цифр]Z, без leap second. Повтор CI ожидается; M00-04/M01-04 открыты. 16/80 = 20%, прирост 0 п.п.

- 05.12.2026, G0-007a: PASS, run 47541851776, job 145741654624, SHA c928c14c09ba539bce333efc52c1eb20378ab107. Все 12/12 групп тестов частичной схемы прошли. Полный API/IPC ещё не реализован; M00-04/M01-04 открыты. 16/80 = 20%, без прироста.

- 05.12.2026, G0-008: расширена схема RegistryEntry, MealPlan, FactEnvelope и payload CGM/MEAL/INJECTION, Correction, Receipt; добавлены 7 групп синтетических проверок. Только формат: авторизация, SQLite, идемпотентность и проверка источника ещё не реализованы. CI ожидается; 16/80 = 20%, без прироста.

- 05.12.2026, G0-009: добавлен отдельный CI API 36 с реальным чужим сертификатом М01 и его тестового APK; проверяются доверенный доступ до/после, отказ чужому подписанту, отсутствие выдачи маркера, неизменность CORE. Не повторяются успешные SAF/ArchiveGate. CI пока не подтверждён. INT-02 открыт. Общая готовность 16/80 = 20%.

- 05.12.2026, G0-008 PASS: run 47542392029, job 145743374721, SHA 9fcb4197f91f45b178efb72c8a089be34d239c13; 19/19 групп тестов схемы. Полный контракт, типизированные клиенты, SQLite и runtime-авторизация ещё открыты. G0-009 run 47542516901 IN_PROGRESS, SHA 08f18c38138d4ed27c645e56869c6d45d614a9df. 16/80 = 20%; интеграция 2/10. Далее: контракт ModelResult, реестр и проверка свежести результатов, затем подтверждение IPC; не повторять успешный G0-008 без изменения входов.

- 05.12.2026, G0-009 PASS: run 47542516901, job 145743745918, SHA 08f18c38138d4ed27c645e56869c6d45d614a9df, artifact 15941394591. Доверенный М01 получил маркер до/после, чужой сертификат получил SecurityException на реальном IPC, маркер не выдан; CORE сохранён. INT-02 закрыт на синтетическом стенде. 17/80 = 21,25%, +1,25 п.п.; интеграция 3/10. Рабочий API и данные ещё не испытаны.

- 05.12.2026, G0-010: добавлены ModelResult/ModelRange и 4 группы синтетических проверок (диапазон/точка, UNKNOWN без ложного нуля, покрытие/время, область/единицы/происхождение). Консервативный проектный барьер: численный результат требует доказанного покрытия; CALC только TEST; все результаты NOT_FOR_TREATMENT. Проверка формата не подтверждает доказательства покрытия, свежесть относительно текущего снимка или реальную авторизацию. CI ожидается; 17/80 = 21,25%, без новых критериев.

- 05.12.2026, G0-010 PASS: run 47542951935, job 145745101347, SHA dba346aa69b4718fd9d21a9738b2f12063a11b00; 23/23 групп тестов схемы. Полный рабочий API и доказательства происхождения результата пока открыты. 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-011: добавлены типизированные Java 17 Metadata/Expected и проверка соответствия метаданных. METADATA_MATCH не означает право на данные, подлинность доказательства или медицинский допуск. Expected должен формироваться CORE независимо; IPC/SQLite пока не подключены. 29 синтетических проверок, результат CI ожидается. Изменение contracts автоматически запускает затронутый Android G0; не запускать его повторно вручную. 17/80 = 21,25%, без прироста.

- 05.12.2026, G0-012: опубликованы JournalQuery/PageRequest/JournalPage/ChangesRequest/ChangesPage/ReceiptLookup, 3 группы тестов формата и локальных инвариантов. Полуоткрытый период [start,end), порядок UTC/factId, размер 1..500, явная полнота, ревизии изменений. Это проектный формат: выборка на сервере, привязка непрозрачного курсора к identity/запросу/снимку, проверки stale и атомарность SQLite ещё не реализованы. CI ожидается; 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-012 PASS: run 47544729162, job 145750685184, SHA 6ef0bb48b8f26d6425ffc00febf9039682c362fd. 26/26 групп проверки схемы, 29/29 Java metadata. Android regression G0-011 PASS, artifact 15942736138. API чтения остаётся проектом до реализации IPC, SQLite и серверных курсоров. 17/80 = 21,25%, интеграция 3/10; новых закрытых критериев нет.

- 05.12.2026, G0-013: исправлены два дефекта проекта API: selectionComplete отделён от transferComplete, изменения используют (revision, ordinal), checkpoint только по завершённой цепочке. Добавлены негативные и позитивные сценарии. CI ожидается. 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-014: изолированный SQLite-прототип и 8 групп тестов: атомарная ревизия/ordinal, идемпотентность при повторном открытии, конфликт ID/версии, rollback до/после квитанции, stale snapshot и отказ по старой эпохе. SQL и Python находятся только в tests/, не включаются в APK; это доказательство механизма, не рабочее хранилище CORE, не фактический restore. CI ожидается. 17/80 = 21,25%.

- 05.12.2026: G0-013 PASS, run 47546126249, job 145755029211, SHA e3cf690e69167156bb1dc611c228ce9d48211663: 26/26 групп схемы, 29/29 Java. G0-014 PASS, run 47546234544, job 145755369470, SHA f1ba10816b5721e1b00a6cef723f30e4fc7dc227: 8/8 SQLite reference tests. Доказан изолированный механизм транзакции на временной SQLite, не рабочая Android DB, не реальный restore. Ни один локальный критерий ещё не выполнен целиком. 17/80 = 21,25%, интеграция 3/10. Далее: нативное изолированное хранилище Android CORE, доверенный контекст владельца/профиля, проверка отката и квитанции в Android; затем защищённое чтение и курсоры. V3 не изменялась, прототип не содержит донорского кода.

- 05.12.2026, G0-015: нативный debug-only SQLiteOpenHelper, транзакции, scope профиля/владельца, устойчивые квитанции, rollback и optimistic version; две instrumentation-фазы с force-stop/PID и сверкой digest. Fixture отдельно в androidTest, база синтетическая и удаляется после verify. Нет экспортированного IPC, реального restore и рабочей медицинской БД. CI ожидается; 17/80 = 21,25%.

- 05.12.2026: G0-015 CI run 47546798002, job 145757114930, SHA 76b99c329dd374aa737bbced6583ae5861d09536 — сборка IN_PROGRESS. Параллельный read-only аудит происхождения 10 кандидатов CORE/Журнал: 9 точных совпадений в ведомостях, но публичное распространение не разрешено; 1 не совпал по blob. V4 сейчас публичный. Вывод: не переносить эти исходники; продолжить самостоятельную реализацию, сохранить требования и независимые тесты. Закрытые данные не опубликованы, V3 не менялась. 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-015 PASS: run 47546798002, job 145757114930, SHA 76b99c329dd374aa737bbced6583ae5861d09536, artifact 15944511194. Android SQLite: rollback, scope, устойчивый receipt после смены PID 5390→5423 и совпадение digest; регрессия IPC/обновления PASS. Это debug-only стенд; полный CORE/restore остаётся открытым. 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-016/017: добавлены нативная scoped выборка изменений, непрозрачные ограниченные по TTL одноразовые курсоры, проверка UID/scope/generation/epoch/revision, 501 запись и негативные сценарии; отдельный эксперимент аварийной гибели процесса до/после COMMIT, восстановление по тому же ID. Caller — синтетическая внутренняя identity, не реальная IPC авторизация. Вся оснастка debug/androidTest, данных реальных нет. CI ожидается; 17/80 = 21,25%.

- 05.12.2026, G0-018: добавлено независимое испытание SQLite backup/restore (6 групп). Реальный резервный файл из временной базы, SHA-256 из доверенной оснастки, проверка целостности, транзакционная замена, монотонные epoch/revision, отказ старым операциям и курсорам, откат при сбое. Нужен полный снимок после restore, не читать старую цепочку изменений. Это тестовая эталонная реализация; не Android backup, не импорт произвольного файла, не гарантия восстановления после потери всего устройства. CI ожидается.

- 05.12.2026, G0-020: независимый Java policy, deny-by-default, сверка доверенной identity/registry, профиль/domain, API, операция и capability. Полная матрица 7×3×12 и негативные сценарии. M04/05 WORK запрещён, M06 только TEST. ALLOW — лишь проверка порта, не право на конкретный тип/владельца/данные; Android adapter не подключён. CI ожидается.

- 05.12.2026: G0-016/017 PASS, Android API 36 run 47547801738, job 145760296200, SHA f1b8500c57cd9c00cdca6c769a4bbda09e458478, artifact 15944197945. 501 scoped records, cursor identity/expiry/stale/epoch; реальная гибель процесса до/после COMMIT, устойчивая квитанция и отсутствие дублей, регрессия обновления PASS. G0-018 PASS 6/6 restore reference; G0-019 PASS 23/23 JournalProjection; G0-020 PASS 266/266 Java policy (run 47548243415, job 145761705563, SHA 1cf863369074fad13b503cdfe658a7de3df241ea). Все пакеты синтетические/частичные, рабочий API не завершён. 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026, G0-021: AccessPolicy включён в CORE и используется ProbeProvider при реальном IPC; доверенная identity строится по Binder UID, PackageManager, текущему сертификату и meta API. Проверяемый домен TEST, только marker. В существующий CI добавлены foreign signer с той же сборкой и контроль удаления тестовой базы/sidecar. CI ожидается; 17/80 = 21,25%.

- 05.12.2026, G0-022/023: debug-only read provider и M01 JournalIpcClient подключены к отдельным APK. Фиксированный синтетический scope, реальная identity, registry generation и install key, 3 страницы на 501 запись, запрет чужого владельца/профиля, повторного курсора, отключённого и чужого подписанта, удаление тестовой БД. Seed только androidTest; release provider отсутствует. Проекция пока metadata-only, без рабочего журнала, медицинских фактов и полноценного снимка/restore. CI ожидается; 17/80 = 21,25%.

- 05.12.2026: G0-021 PASS Android API36, run 47548467267, job 145762404853, artifact 15944598555. G0-022/023 Android CI run 47549289421, job 145765020451 IN_PROGRESS; SHA a3a63927ca21470b71bc1842b4d8b2c1cf4dfd32, реальные синтетические страницы/М01, итог пока не доказан. G0-024 PASS 21/21 JournalReport, run 47549442041, job 145765501946, SHA 6ff96f047459d740561d1380b45b63e187d60b3a. G0-025 PASS 21/21 PortionLedger, run 47549579341, job 145765937273, SHA 984a9bfce5cda00941b63850f2d23a67cb1cf9e1. Два независимых Java слоя ещё не включены в рабочие APK; реальные каталоги, полный IPC/CGM и медицинские факты не подключены. 17/80 = 21,25%, интеграция 3/10; критерии не закрыты частичными тестами.

- 05.12.2026, G0-026/027: Java FactIntent и InjectionRecord для учёта уже совершённого факта, immutable ID/digest, явное подтверждение, переход UNKNOWN_OUTCOME к сверке квитанции, проверка профиля/эпохи/владельца, отдельные классы записи и явная связь. Не дозирование, не рабочая запись, не сохранение намерения на диск. CI ожидается; изменение contracts также запускает Android G0. G0-022/023 Android PASS, artifact 15945645275. 17/80 = 21,25%.

- 05.12.2026, G0-029: схема SubmitFact/Receipt/OperationError разделяет недоверенный запрос, подтверждённую связанную квитанцию и отказ без выдачи данных. Проверки owner/fact/version/digest injection полей, времени, вложенного payload, ключа квитанции. Не реализованы runtime writer, канонический digest обеих сторон и durable outbox. CI ожидается; 17/80 = 21,25%.

- 05.12.2026: G0-022/023 PASS Android API36, 501 синтетическая запись, artifact 15945645275. G0-026/027 PASS 30/30 FactIntent, run 47549950547, job 145767106084. G0-028 PASS 27/27 schema, run 47550093415, job 145767562275. G0-029 PASS 28/28 schema и 29/29 Java, run 47550252787, job 145768059583, SHA 2e7f81ecd0ba8165a733c0339721a7ecdf836570. Android regression run 47549950526, job 145767106323: in_progress / ожидается. Все работы пока частичные, рабочий write IPC, persist намерений, полный журнал и реальный CGM не подключены. Отдельная квитанция коррекции от M01 ещё не закреплена. 17/80 = 21,25%; интеграция 3/10. Клинический допуск отсутствует.

- 05.12.2026, G0-033: CORE FactService typed TEST-only boundary, AccessPolicy, привязка owner к trusted registry, независимый пересчёт digest/агрегатов, scoped lookup, отказ без выдачи лишних данных, UNKNOWN при ошибке или несовпадении квитанции. Fake Store проверяет replay/conflict/epoch/явную связь; реальная транзакция, Binder adapter и JSON decode ещё не реализованы. CI ожидается.

- 05.12.2026, G0-034: отдельный Correction/CorrectionReceipt, actor ≠ owner, epoch и optimistic version, VOID сохраняет payload/время, replacement требует явный ввод, lookup различает тип операции. Внешняя коррекция CGM консервативно отложена до отдельной проверки, исходные измерения не переписывать. Схема и тесты, runtime correction не реализована. CI ожидается.

- 05.12.2026: G0-030/031 PASS FactCodec 17/17 + FactIntent 31/31, run 47551006021 job 145770482794, SHA 6e09628009047dc1d6055124fe6609f0db2e4d10; PortionLedger 21/21 (47551006050/145770482950). G0-032 PASS IntentStore 22/22, 47551227616/145771148737, SHA e7b88017d0d3a60a7f0e150f20fa6f959a221e5f. G0-033 PASS FactService 21/21, 47551393352/145771676897, SHA 6baaf0560b9ab50b1e4dfac7faca2b3e74dc9741. G0-034 PASS schema 29/29 + Java ResultStamp 29/29, 47551579284/145772258449, SHA f27527bc18b6db29af5c682219c69b04aafe1552. Android G0 regression PASS, 47551006070/145770483336, artifact 15945159861. Все запущенные CI завершены. Новые storage/service испытаны на JVM с synthetic data/fake Store; не подключены к Android write IPC. Нет фактических CGM/рабочих записей; correction runtime и независимый клинический допуск отсутствуют. 17/80=21,25%, интеграция 3/10; прирост 0 п.п.

- 05.12.2026, G0-036: подготовлены TypedFixtureStore и TypedFixtureProof в отдельном staging sourceSet core/domain/android. Нативная SQLite хранит synthetic fact/meal_line/injection/receipt, decimal TEXT без преобразования, связанный MEAL в той же области, транзакционный rollback и lookup. Код ещё не компилировался на Android; подключение к sourceSet и запуск после завершения текущих CI. Нет внешнего writer, коррекции, production storage или клинических данных. 17/80 = 21,25%.

- 05.12.2026, G0-037: подготовлен FactWire, отдельная Java библиотека не APK. Ограниченный бинарный транспорт Submit/Lookup/Committed/Error: version/tag, UTF-8, canonical decimals/UTC, bounded fields 1024 bytes и packet 128 KiB, max 500 items, строгий отказ trailing/unknown; owner/digest только в ответе. Транспорт не удостоверяет caller и не заменяет FactService. Проверки синтетические; CI ожидается. 17/80 = 21,25%.

- 05.12.2026, G0-038: staged native TypedFixtureStore/Proof подключены только к debug/AndroidTest, внутренний TypedFixtureTransport переводит FactWire в FactService, обратно связанную квитанцию. В одном G0 CI добавлен seed/verify с PID/digest, malformed packet и wrong actor denial, точные decimal/null, явная связь, rollback, epoch rejection, cleanup. Внешний write IPC ещё не открыт. CI ожидается; 17/80 = 21,25%, интеграция 3/10.

- 05.12.2026: G0-035 PASS Android API36, run 47551869346/job 145773174178, artifact 15945649262, SHA bc2e5c004aa0df3577d49e1f777aa4c61b495699: отдельные технические APK М02/М03, установка/запуск, разные UID, отказ неразрешённых портов. G0 regression 47551869409 PASS, artifact 15945579847. G0-036 нативный typed SQLite подготовлен и включён в G0-038, run 47552488522/job 145775124969 IN_PROGRESS (сборка прошла, испытания Android 16 продолжаются), SHA c72f1c89925d2bb8da094bd61a1b96c0ed03b949. G0-037 PASS FactWire 27/27 (47552297561/145774516160), SHA 3c20fd25a20766cb2bd920f6eeb88b880f3223ac. G0-038 повтор JVM FactService 21/21 PASS (47552488755/145775125884), Android outcome пока не подтверждён. G0-039 PASS ManualCatalog 27/27 (47552657601/145775642392), SHA c10987b1209dd9cf2e02855986881d9fe4eaab07. Каталог пока in-memory, нет рабочего UI, реальных данных/внешнего write IPC, клинический допуск отсутствует. 17/80=21,25%, интеграция 3/10; прирост 0 п.п.

- 05.12.2026, G0-040/041/042: debug-only TypedFixtureProvider с явной проверкой calling permission, UID/package/cert, фиксированной TEST областью и закрытым по умолчанию gate; отдельные M02/M03 clients, FactWire и durable IntentStore. Сквозная оснастка: две записи, 2 позиции еды, явная ссылка, повтор/конфликт, восстановление по квитанции после force-stop, wrong port/profile/malformed/foreign signer, disable, контроль БД и очистка. CI ожидается; никакого production writer, реального учёта или лечебных функций. 17/80 = 21,25%.

- 05.12.2026, G0-043: Java CGM intake, raw preserved, versioned one-time conversion, trust/quality/freshness separately, dedupe by profile/source/event, conflicts retain original, no cross-source merge. In-memory reference only. Engineering divisor 18.0 pending source-adapter confirmation; no real xDrip connection, persistence, clinical validation or proof of history completeness. CI pending.

- 05.12.2026, G0-044: реализован независимый read-only XdripSgvAdapter по публичному описанию протокола; SGV всегда mg/dL, display units_hint не применяется как unit, _id и epoch millis обязательны, отсутствие значения не ноль, loopback всегда UNVERIFIED_SOURCE, история не доказана. Это map decoder, не HTTP-клиент, не физический xDrip и не рабочий CGM. CI ожидается. Источники протокола сохранены в WORKLOG; код xDrip не копировался.

- 05.12.2026, G0-045: staged TypedJournalProvider/Client/Proof prepared, read-only fixed scope M01, single transaction snapshot, explicit NOT_PROVEN, partial meal nutrients remain unknown, exact typed IDs/link and historical totals, max500 fail-closed. Staged code not built or published as tested; sourceSet and CI wiring after active G0 completes. 17/80=21,25%.

- 05.12.2026, G0-046: G0-045 staged reader wired to debug/AndroidTest after previous Android regression 47553852930 PASS. New G0-new-apps builds 4 APKs from one SHA, reads exactly the two linked records into M01 Report, checks unknown total, revision, IDs, linkage, writer denial and M02/M03 reader denial. Scope is bounded synthetic snapshot only, full journal pagination/CGM/correction still open. CI pending; no progress criteria closed.

- 05.12.2026: G0-038 PASS native typed SQLite API36 47552488522/145775124969, artifact 15946522205. G0-040/041/042 PASS real synthetic M02/M03 IPC, linked facts, durable receipt reconciliation, wrong port/profile and malformed request denied, disabled/foreign signer denied, cleanup; run 47553852881/job 145779396414, artifact 15946419958, SHA fb30d28d0ae646328abf20d99fc86be65b7e5cc4. Regression 47553852930/145779396645 PASS. G0-043 PASS CgmIntake 20/20 (47554028414/145780006325); G0-044 PASS XdripSgvAdapter 15/15 + CgmIntake 20/20 (47554203217/145780582162), SHA 611b7009a547540e00339b34212a32e4a2c7305a. Web Service protocol source docs verified, no actual HTTP client or physical xDrip, normalization divisor engineering convention pending compatibility proof. G0-045/046: typed snapshot and journal report adapter connected, SHA 92c3625b7b0bc122a36ec4f1374fd20e9152a257; new 4-APK run 47554527430 and regression 47554527415 pending; no PASS claim. 17/80=21,25%, integration 3/10; no full criteria closed. All new write/read fixtures debug-only; no real medical data or clinical dose calculations. Next: confirm typed journal and regressions; implement actual bounded local HTTP read + verified ContentProvider adapter only after authoritative API discovery, then persistent CGM storage, source and settings UI; continue correction runtime and real UI M02/M03. No clinical recommendation or permission to use test APKs for care.

- 05.12.2026, G0-047: read-only XdripHttpReader fixed loopback, GET count limit, proxy/redirect disabled, 256 KiB cap, connect/read timeout and body deadline, strict bounded UTF-8/JSON, exact decimal and duplicate key rejection. Local synthetic HttpServer tests only; not yet Android sourceSet or real xDrip; trust remains UNVERIFIED_SOURCE, no persistence or polling. CI pending. G0-046 PASS 4 APK, no full criteria closed.

- 05.12.2026, G0-048: debug-only CgmFixtureStore + instrumentation proof, SQLite batch transaction, raw value/unit/time/source and normalization version, exact numeric storage, duplicate/conflict retain original and revision, source/profile separation, dynamic freshness, rollback/restart/cleanup. Separate test DB, no authenticated real source, no external IPC, no real medical records. SourceSet debug only, Android CI pending. Full criteria unchanged.

- 05.12.2026 G0-049: независимый CgmChart; фильтрация profile/source, полуоткрытый UTC интервал, сохранение канонических точек, разрывы missing interval/unknown/conflicting time, explicit latest quality/freshness, no extrapolation/history proof, max10000 fail-closed. Только synthetic JVM; UI и runtime CGM не подключены. CI pending.

- 05.12.2026 G0-050: XdripDisplayContract independently implements exact provider package/authority/single signer/version approval, fixed bg selection, separate display identity and stale flags; pin absent or changed → deny. Identity matched does not prove CGM correctness; result UNVERIFIED_SOURCE, history NOT_PROVEN, no normalization for display/real records. JVM synthetic tests only; Android binding and actual approved cert/installed version pending.
