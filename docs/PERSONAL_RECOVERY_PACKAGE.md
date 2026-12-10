# Личный комплект с первым восстановлением

Режим `--personal-recovery` у `tools/build-owner-work-set.py` выбирает обычные функциональные CORE, М02 и М03 с одним поколением защищённого протокола. М01 остаётся обычным. Это отдельный режим от `--functional-v2-fresh-install` без восстановления и от `--protected-recovery-test` для эмулятора.

Сборку выполняют локально из чистой, явно согласованной ревизии с четырьмя уже заведёнными ключами владельца. Не передавать ключи в облако и не использовать временные подписи как подписи владельца. Для CORE, М02 и М03 требуются предусмотренные сборщиками версии не ниже 2.

```sh
python3 tools/build-owner-work-set.py --personal-recovery --expected EXPECTED.json --keys-dir LOCAL_KEYS --out NEW_BUNDLE
python3 tools/verify-work-set.py verify --personal-recovery --expected EXPECTED.json --apks NEW_BUNDLE --build-tools "$ANDROID_SDK_ROOT/build-tools/34.0.0" --inventory NEW_BUNDLE/apk-inventory.json
```

Ведомость с областью `personal-recovery-package-identity` фиксирует точные четыре APK, хэши, сертификаты и версии. Она проверяет отсутствие подмены обычным или испытательным APK и что экран первого восстановления не экспортирован. Это не результат Android-приёмки, не разрешение на установку поверх существующей базы; первый сценарий восстановления предназначен только для чистого профиля. Реальный датчик и медицинские расчёты не относятся к этой проверке.

Обычные `check-work-update.py` и `check-installed-work-set.py` не принимают эту ведомость. Новый профиль не открывает путь обновления.

Для двух точных локальных комплектов личного режима `tools/check-work-update.py --compare-personal-recovery` выполняет `offline-personal-identity-comparison`. Укажите каталоги `--current` и `--candidate`, файлы пинов `--current-pins` и `--candidate-pins`, а также `--build-tools`. Сверяются обе ведомости и их APK. Это не разрешение на обновление, миграцию или установку поверх базы. Обычный и QA-комплекты, устройство и `update-lineage.json` в этом режиме не поддерживаются.
