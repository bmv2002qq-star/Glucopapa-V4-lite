# API V1 — границы контракта CORE
Статус: проект G0-002, не реализованный медицинский API. G0 Probe остаётся самостоятельным транспортным стендом. Никаких медицинских формул в этом документе.

## 1. Идентификация и права
- CORE устанавливает identity по Android UID, точному package name и проверенному сертификату; не доверяет идентификаторам отправителя из JSON. Авторизация выполняется на каждый вызов, отключение отзывается немедленно. TEST и рабочий контур имеют разные пакеты, authorities, хранилища и разрешения. TEST не читает рабочий CGM или журнал.
- Registry: moduleId, packageName, signingCertSha256, apiMin/apiMax, capabilities, enabled, visible, installedVersionCode. Только CORE меняет реестр после проверки фактически установленного пакета. Видимость не является разрешением.
- Запрещено по умолчанию; новые модули получают минимальные явно зарегистрированные capabilities. Не использовать общий UID или прямой SQL.
- Ломающие изменения — новый major. Minor может добавлять необязательные поля; неизвестные значения enum, влияющие на безопасность, приводят к отказу.

## 2. Снимок, покрытие и время
SnapshotStamp = profileId, schemaVersion, apiMajor, revision, inputRevision, restoreEpoch, settingsRevision, asOfUtc.
- Все версии целые, неотрицательные; profileId непрозрачный, непустой; время UTC с отдельной настройкой часового пояса отображения.
- Снимок создаётся транзакционно. Непрозрачный курсор страницы связан со снимком, запросом и вызывающим пакетом; размер 1..500. Изменение входов/профиля/эпохи делает старые результаты непригодными. Не склеивать страницы разных ревизий.
- revision меняется при устойчивом изменении данных, inputRevision — при изменении входных фактов или применимых настроек; результат модели сам не меняет inputRevision. restoreEpoch изменяется при восстановлении. Время само по себе инвалидирует просроченные результаты.
- Coverage = selectionComplete, realHistoryStatus (UNKNOWN / NOT_PROVEN / PROVEN), windowStartUtc, windowEndUtc, reasons, evidenceRef при PROVEN. Полнота чтения не доказывает полноту реально совершённых действий. Пустая выборка не означает отсутствие еды/инъекций.

## 3. Факты и единицы
FactEnvelope = factId, profileId, ownerModuleId (назначает CORE), kind, recordVersion, source, state, occurredAtUtc, confirmedAtUtc, recordedAtUtc, idempotencyKey. Payload выбирается по kind.
- CGM: rawValue, rawUnit, normalizedValueMmolL, measuredAtUtc, receivedAtUtc, sourceId, quality (VALID / UNVERIFIED_SOURCE / INVALID / UNKNOWN), freshness (FRESH / STALE / UNKNOWN), trend nullable. Перевод единиц выполняет CORE один раз. Совпадение с другой точкой не подтверждает полноту истории. Не смешивать архив и текущий источник.
- MealPlan — отдельный тип, не подтверждённый факт. MealFact: фактическая порция, единица г или мл, carbsG nullable при неизвестности, необязательные нутриенты и их происхождение, фактическое время, optional planId. Не считать неизвестное нулём и не подменять факт планом.
- InjectionFact: фактически введённое количество в ЕД, класс RAPID/BASAL, идентификатор препарата, фактическое время и подтверждение, optional mealFactId. Никакой записи из расчёта дозы. Не связывать по одному совпадению времени.
- Correction: factId, expectedRecordVersion, requestId, новый payload. CORE атомарно сохраняет новую версию и историю. Отмена — изменение состояния, не уничтожение истории.
- Receipt: requestId, outcome, factId/recordVersion при наличии, revision, restoreEpoch. Повтор того же ID и содержимого возвращает прежний исход; иное содержимое — CONFLICT. UNKNOWN_OUTCOME не даёт разрешения повторить физическое действие.

## 4. Порты
| Метод | Клиенты | Ограничение |
|---|---|---|
| registry/read | CORE, M01–M06 | только необходимые сведения |
| readSnapshot/readPage/readChanges | M01–M06 | типы и диапазоны по capability |
| effectiveSettings | M02/M04/M05/M06 | разрешённые параметры, действующая версия/время, предложения отдельно |
| submitMealPlan/submitMealFact | M02 | план отдельно от подтверждённого факта |
| submitInjectionFact | M03 | подтверждённое фактическое действие |
| requestCorrection | M01/M02/M03 | CORE проверяет разрешённый тип, версию и владельца |
| lookupReceipt | M01/M02/M03 | только доступные владельцу операции |
| publishModelResult | M04/M05/M06 | собственный тип модели; только TEST/RESEARCH |
| readModelResult | M01/M02/M06 | разрешённый тип; не считать клинически пригодным |
| import/restore/settings write/registry write | CORE | отдельные доверенные операции |
CGM пишет только CORE через проверенный источник. M04 получает подтверждённую еду и параметры модели; M05 — подтверждённые быстрые инъекции и параметры модели; M06 — только изолированный синтетический контур. M01 читает факты и запрашивает исправление, не пишет SQL. Не дублировать связанные сессии и факты.

## 5. Результат модели
ModelResult = modelId, modelVersion, scope (TEST/RESEARCH), profileId, asOfUtc, validUntilUtc, inputRevision, restoreEpoch, settingsRevision, inputDigest, coverage, status, reasons, unit, value nullable, range nullable, eligibility.
- UNKNOWN / INVALID / STALE не содержат пригодного численного результата. MODEL_ESTIMATE сохраняет ограничения и происхождение. Диапазон без точки не превращать в среднее. Неявного нуля нет.
- Сверять профиль, epoch, inputRevision, settingsRevision, версию модели и срок действия. Результат не создаёт инъекцию, не изменяет настройки и не разрешает реальную дозировку.
- Общие ошибки: DENIED, DISABLED, INCOMPATIBLE_API, INVALID_INPUT, UNKNOWN_SOURCE, STALE_SNAPSHOT, CONFLICT, UNKNOWN_OUTCOME, NOT_PROVEN, NOT_AVAILABLE. Ошибка не маскируется пустой успешной выдачей.

## 6. Приёмка до закрепления API V1
1. Машиночитаемая схема и типизированные DTO; однозначные единицы, обязательность полей и enum.
2. Контрактные тесты прав, неизвестности, ревизий, stale/restore, конфликта ID, план/факт, диапазон/точка.
3. Привязка к SQLite-транзакциям и реальному проверенному IPC; локальные и интеграционные испытания разделены.
4. Проверка отсутствия доступа TEST к рабочему контуру; без публикации медицинских данных.
До этих работ M00-04 и M01-04 не закрывать.

## 7. Машиночитаемая часть 1
`api-v1.schema.json`: SnapshotStamp, Coverage, PortDeclaration. PortDeclaration — статический список допустимых пар модуль/порт, не доказательство права; identity, capability, TEST/RESEARCH и ограничения данных проверяются CORE при каждом запросе. Проверка дат и порядка окна дополнена в тестах. Формат первой версии фиксирует schemaVersion/API major 1. Остальные DTO, типизированные клиенты, транзакции, IPC и runtime-тесты пока отсутствуют.

Уточнение G0-007: канонический UTC для проекта — `YYYY-MM-DDTHH:mm:ss[.fraction]Z`, 1–9 цифр дробной части при наличии, календарно допустимое время (без leap seconds). Проверяющий код обязан явно включать проверку календаря; одного ключа JSON Schema `format` недостаточно. Временные границы сравнивать без потери наносекунд. Это технический выбор формата проекта, не подтверждённая реализация рабочего IPC.
