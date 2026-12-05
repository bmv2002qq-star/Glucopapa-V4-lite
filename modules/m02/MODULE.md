# M02 — Моя тарелка

Путь: `modules/m02/`. Общие правила: [REGULATION.md](https://github.com/bmv2002qq-star/Glucopapa-V4-lite/blob/main/REGULATION.md).

Входы: Каталог с происхождением, порции, ручной ввод.

Выходы: План отдельно от подтверждённой еды, время, нутриенты, квитанция.

Исходный аудит: Q04/Q17; недостающий актив каталога, копирование плана в факт и ограничения ручного ввода выявлены. Отдельный аудит 0.4 не найден.

## Критерии готовности

- [x] M02-01 — Определить назначение, границы, входы и выходы — доказательство: разделы 3–6 REGULATION.md, первичный аудит V3.
- [x] M02-02 — Провести первичный статический аудит входов и зафиксировать разрывы — доказательство: разделы 3–6 REGULATION.md, первичный аудит V3.
- [ ] M02-03 — Подтвердить точные доноры, каталог и права либо независимую реализацию
- [ ] M02-04 — Зафиксировать контракт каталога, порций, плана и факта
- [ ] M02-05 — Реализовать каталог и корректные единицы/нутриенты
- [ ] M02-06 — Реализовать порции, ручной ввод, редактирование плана
- [ ] M02-07 — Реализовать подтверждение факта и квитанции
- [ ] M02-08 — Пройти TC-PLATE: порции, единицы, ручной ввод
- [ ] M02-09 — Пройти тесты план/факт, неизвестных значений и повторов
- [ ] M02-10 — Собрать и проверить запуск APK М02

## История
- 05.12.2026, G0-001b: исходная оценка 2/10 (20% контрольных критериев); завершено только определение задачи и первичный аудит, код и тесты V4 отсутствуют. Дальше: Подтвердить точные доноры, каталог и права либо независимую реализацию.

- 05.12.2026, G0-025: независимый Java PortionLedger М02, известные нутриенты по точной базе 100 г/мл, неизвестность, provenance/version, строгие единицы без придуманной плотности, план отделён от явно введённого факта, неизменяемый draft, 21 синтетическая проверка. Нет реального каталога, записи CORE, UI, инсулиновых формул и APK М02. CI ожидается.

- 05.12.2026: G0-021 PASS Android API36, run 47548467267, job 145762404853, artifact 15944598555. G0-022/023 Android CI run 47549289421, job 145765020451 IN_PROGRESS; SHA a3a63927ca21470b71bc1842b4d8b2c1cf4dfd32, реальные синтетические страницы/М01, итог пока не доказан. G0-024 PASS 21/21 JournalReport, run 47549442041, job 145765501946, SHA 6ff96f047459d740561d1380b45b63e187d60b3a. G0-025 PASS 21/21 PortionLedger, run 47549579341, job 145765937273, SHA 984a9bfce5cda00941b63850f2d23a67cb1cf9e1. Два независимых Java слоя ещё не включены в рабочие APK; реальные каталоги, полный IPC/CGM и медицинские факты не подключены. 17/80 = 21,25%, интеграция 3/10; критерии не закрыты частичными тестами.

- 05.12.2026, G0-026/027: Java FactIntent и InjectionRecord для учёта уже совершённого факта, immutable ID/digest, явное подтверждение, переход UNKNOWN_OUTCOME к сверке квитанции, проверка профиля/эпохи/владельца, отдельные классы записи и явная связь. Не дозирование, не рабочая запись, не сохранение намерения на диск. CI ожидается; изменение contracts также запускает Android G0. G0-022/023 Android PASS, artifact 15945645275. 17/80 = 21,25%.

- 05.12.2026, G0-028: исправлена неутверждённая схема MealPlan/MealPayload: 1..500 отдельных позиций с единицами, источником/версией и rowId; агрегаты точные при полном знании, иначе null (известный subtotal остаётся представлением, не полной суммой). Проверки уникальности, суммы Decimal, вложенного факта/коррекции/журнала, старого формата. Это ломающая правка проекта до фиксации API, без миграции пользовательской БД; реальные каталог/IPC ещё не подключены. CI ожидается.

- 05.12.2026, G0-029: схема SubmitFact/Receipt/OperationError разделяет недоверенный запрос, подтверждённую связанную квитанцию и отказ без выдачи данных. Проверки owner/fact/version/digest injection полей, времени, вложенного payload, ключа квитанции. Не реализованы runtime writer, канонический digest обеих сторон и durable outbox. CI ожидается; 17/80 = 21,25%.

- 05.12.2026: G0-022/023 PASS Android API36, 501 синтетическая запись, artifact 15945645275. G0-026/027 PASS 30/30 FactIntent, run 47549950547, job 145767106084. G0-028 PASS 27/27 schema, run 47550093415, job 145767562275. G0-029 PASS 28/28 schema и 29/29 Java, run 47550252787, job 145768059583, SHA 2e7f81ecd0ba8165a733c0339721a7ecdf836570. Android regression run 47549950526, job 145767106323: in_progress / ожидается. Все работы пока частичные, рабочий write IPC, persist намерений, полный журнал и реальный CGM не подключены. Отдельная квитанция коррекции от M01 ещё не закреплена. 17/80 = 21,25%; интеграция 3/10. Клинический допуск отсутствует.

- 05.12.2026, G0-030/031: общий FactCodec для M02/M03, canonical decimal, null/zero, сортировка rowId, строгий UTF-8, length-prefixed SHA-256 с доменом/версией, confirmed digest включает ключ операции/время подтверждения. M02 пересчитывает данные из actual, M03 использует общий codec. Согласованы отдельные CI. Hash не подпись, CORE обязан вычислить его независимо; JSON adapter, durable outbox и write IPC ещё отсутствуют. CI ожидается; 17/80 = 21,25%.

- 05.12.2026, G0-032: независимый metadata-only IntentStore, CAS-переходы, файл с checksum, atomic move + fsync, межпроцессная блокировка, отказ при повреждении и восстановление по исходному ключу. Тест двух отдельных JVM на единственную запись SUBMISSION_STARTED; нет автоповтора и payload. Это shared-библиотека, не восьмой APK; Android storage adapter, клинические данные, UI и write IPC ещё не подключены. CI ожидается.

- 05.12.2026, G0-033: CORE FactService typed TEST-only boundary, AccessPolicy, привязка owner к trusted registry, независимый пересчёт digest/агрегатов, scoped lookup, отказ без выдачи лишних данных, UNKNOWN при ошибке или несовпадении квитанции. Fake Store проверяет replay/conflict/epoch/явную связь; реальная транзакция, Binder adapter и JSON decode ещё не реализованы. CI ожидается.

- 05.12.2026: G0-030/031 PASS FactCodec 17/17 + FactIntent 31/31, run 47551006021 job 145770482794, SHA 6e09628009047dc1d6055124fe6609f0db2e4d10; PortionLedger 21/21 (47551006050/145770482950). G0-032 PASS IntentStore 22/22, 47551227616/145771148737, SHA e7b88017d0d3a60a7f0e150f20fa6f959a221e5f. G0-033 PASS FactService 21/21, 47551393352/145771676897, SHA 6baaf0560b9ab50b1e4dfac7faca2b3e74dc9741. G0-034 PASS schema 29/29 + Java ResultStamp 29/29, 47551579284/145772258449, SHA f27527bc18b6db29af5c682219c69b04aafe1552. Android G0 regression PASS, 47551006070/145770483336, artifact 15945159861. Все запущенные CI завершены. Новые storage/service испытаны на JVM с synthetic data/fake Store; не подключены к Android write IPC. Нет фактических CGM/рабочих записей; correction runtime и независимый клинический допуск отсутствуют. 17/80=21,25%, интеграция 3/10; прирост 0 п.п.

- 05.12.2026, G0-035: отдельные application modules M02/M03, minSdk34, Java 17, собственные domain и общая IntentStore, технические экраны без лечебного ввода, debug permission только для проверки отказа на портах M01, отдельный CI запуска и UID isolation. Рабочая функциональность и интеграция записи ещё отсутствуют. CI ожидается. 17/80 = 21,25%.

- 05.12.2026, G0-037: подготовлен FactWire, отдельная Java библиотека не APK. Ограниченный бинарный транспорт Submit/Lookup/Committed/Error: version/tag, UTF-8, canonical decimals/UTC, bounded fields 1024 bytes и packet 128 KiB, max 500 items, строгий отказ trailing/unknown; owner/digest только в ответе. Транспорт не удостоверяет caller и не заменяет FactService. Проверки синтетические; CI ожидается. 17/80 = 21,25%.

- 05.12.2026, G0-039: ManualCatalog in-memory, независимый каталог ручного ввода, USER_ENTERED provenance, decimal comma/dot, null/zero, g/ml basis, version CAS, hide/show без уничтожения истории. Нет включённых нутриентов реальных продуктов; persistence, UI и права внешнего каталога ещё открыты. CI ожидается. Не изменение активного Android sourceSet.

- 05.12.2026: G0-035 PASS Android API36, run 47551869346/job 145773174178, artifact 15945649262, SHA bc2e5c004aa0df3577d49e1f777aa4c61b495699: отдельные технические APK М02/М03, установка/запуск, разные UID, отказ неразрешённых портов. G0 regression 47551869409 PASS, artifact 15945579847. G0-036 нативный typed SQLite подготовлен и включён в G0-038, run 47552488522/job 145775124969 IN_PROGRESS (сборка прошла, испытания Android 16 продолжаются), SHA c72f1c89925d2bb8da094bd61a1b96c0ed03b949. G0-037 PASS FactWire 27/27 (47552297561/145774516160), SHA 3c20fd25a20766cb2bd920f6eeb88b880f3223ac. G0-038 повтор JVM FactService 21/21 PASS (47552488755/145775125884), Android outcome пока не подтверждён. G0-039 PASS ManualCatalog 27/27 (47552657601/145775642392), SHA c10987b1209dd9cf2e02855986881d9fe4eaab07. Каталог пока in-memory, нет рабочего UI, реальных данных/внешнего write IPC, клинический допуск отсутствует. 17/80=21,25%, интеграция 3/10; прирост 0 п.п.

- 05.12.2026, G0-040/041/042: debug-only TypedFixtureProvider с явной проверкой calling permission, UID/package/cert, фиксированной TEST областью и закрытым по умолчанию gate; отдельные M02/M03 clients, FactWire и durable IntentStore. Сквозная оснастка: две записи, 2 позиции еды, явная ссылка, повтор/конфликт, восстановление по квитанции после force-stop, wrong port/profile/malformed/foreign signer, disable, контроль БД и очистка. CI ожидается; никакого production writer, реального учёта или лечебных функций. 17/80 = 21,25%.

- 05.12.2026: G0-038 PASS native typed SQLite API36 47552488522/145775124969, artifact 15946522205. G0-040/041/042 PASS real synthetic M02/M03 IPC, linked facts, durable receipt reconciliation, wrong port/profile and malformed request denied, disabled/foreign signer denied, cleanup; run 47553852881/job 145779396414, artifact 15946419958, SHA fb30d28d0ae646328abf20d99fc86be65b7e5cc4. Regression 47553852930/145779396645 PASS. G0-043 PASS CgmIntake 20/20 (47554028414/145780006325); G0-044 PASS XdripSgvAdapter 15/15 + CgmIntake 20/20 (47554203217/145780582162), SHA 611b7009a547540e00339b34212a32e4a2c7305a. Web Service protocol source docs verified, no actual HTTP client or physical xDrip, normalization divisor engineering convention pending compatibility proof. G0-045/046: typed snapshot and journal report adapter connected, SHA 92c3625b7b0bc122a36ec4f1374fd20e9152a257; new 4-APK run 47554527430 and regression 47554527415 pending; no PASS claim. 17/80=21,25%, integration 3/10; no full criteria closed. All new write/read fixtures debug-only; no real medical data or clinical dose calculations. Next: confirm typed journal and regressions; implement actual bounded local HTTP read + verified ContentProvider adapter only after authoritative API discovery, then persistent CGM storage, source and settings UI; continue correction runtime and real UI M02/M03. No clinical recommendation or permission to use test APKs for care.
