# Zeta 3.0.1

Android-приложение для статуса и Rich Presence в Discord: тип устройства, автоматическая
активность по приложению на экране и **несколько собственных (кастомных) активностей**
с названием, описанием, картинками, кнопками и таймером.

Zeta — продолжение VendettaPresence 2.0.0 (см. `NOTICE`). Пакет: `app.zeta`, versionCode 11.

> Подробный отчёт: что работает, что проверено и какие ограничения неустранимы —
> [`docs/ZETA_REPORT.md`](docs/ZETA_REPORT.md).

## Установка
1. Установите `Zeta.apk` (Android 7.0+). Это **новый пакет**: старая версия не обновляется,
   а ставится рядом. Удалите старое приложение вручную, если оно больше не нужно.
   Вход и настройки нужно выполнить заново — данные не переносятся.
2. Откройте Zeta, разрешите уведомления (Android 13+).
3. Войдите на официальной странице discord.com внутри приложения или вставьте токен.
4. По желанию: доступ к статистике использования (для автоматической активности) и
   «Без ограничений» в настройках батареи, чтобы система не останавливала сервис.

## Что внутри
* Сессия Discord Gateway с выбранным статусом и типом устройства (Mobile / Desktop).
* Несколько кастомных активностей (до 5 одновременно отправляемых — предел самой Zeta).
  Поля: тип (Играет / Слушает / Смотрит / Соревнуется), название, описание (details),
  состояние (state), большая и малая картинки с подписями, 2 кнопки, таймер,
  Application ID на уровне активности, что показывать в строке статуса.
* Картинки: ссылка `https://…` (через официальный `external-assets` Discord),
  ассет вашего приложения из Developer Portal (`asset:<id>`), или загрузка фото из галереи
  в ассеты **вашего** приложения (системный выбор фото, без разрешения на память).
* Автоматическая активность по приложению на экране (UsageStats).
* Светлая, тёмная, системная и «Чистый чёрный» темы; чёрно-белый стиль.
* Без Xposed/LSPosed: Zeta не внедряется в Discord и не изменяет его.

## Сборка
Готовый скрипт без Gradle (проверен, именно им собран `Zeta.apk`):
```bash
export JAVA_HOME=/path/to/jdk-17 ANDROID_HOME=/path/to/android-sdk   # build-tools 36.0.0, platform android-36
export KOTLIN_HOME=/path/to/kotlinc-2.1.x LIBS=/path/to/jars            # okhttp-4.12.0.jar, okio-jvm-3.6.0.jar
./build.sh                    # → dist/Zeta.apk (подпись v2+v3 ключом keystore/release.jks)
```
Gradle (`./gradlew assembleRelease`) — файлы обновлены (namespace `app.zeta`, без Xposed),
но **сборка через Gradle в среде разработки не запускалась** (не хватило памяти).

### Ключ подписи
`keystore/release.jks`, alias `zeta`, пароль по умолчанию `zeta-release` (переопределяется
переменной `KS_PASS`). Обновления «поверх» возможны только с этим же ключом. Храните его
приватно; для публичного распространения создайте собственный ключ и смените пароль.

### Тест протокола
`tools/gateway-test/run.sh` — запускает настоящий `GatewayClient` против локального мок-сервера
(нужны python3 + `websockets`, kotlinc, JDK 17, okhttp/okio/org.json). Последний прогон: 33/33.

## Структура
```
app/src/main/java/app/zeta/
  App.kt                      каналы уведомлений, тема
  core/      Prefs, SecureStore (Keystore AES-GCM), CustomRpc, AssetUploader, ImageLoader, AppLog …
  gateway/   GatewayClient, DiscordApi, Models (activity JSON)
  detect/    ForegroundDetector, AssetResolver
  service/   PresenceService (foreground service), BootReceiver, QS-плитка
  ui/        MainActivity, LoginActivity, kit/ (Pal, AvatarView, виджеты), screens/
```

## Лицензия
OSL-3.0 (`LICENSE`), сторонние материалы — `NOTICE`.
