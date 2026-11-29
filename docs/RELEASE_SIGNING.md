# Release signing

Internal runbook (Russian, like the other maintainer docs). Never commit the
keystore or its password.

## Ключ

| Что | Где |
|-----|-----|
| Keystore | `F:\My Projects\AgentDroid-keys\agentdroid-release.jks` |
| Alias | `agentdroid` |
| Пароль | `F:\My Projects\AgentDroid-keys\README.txt` (тот же пароль для store и key) |
| Бэкап | `C:\Users\Admin\Documents\AgentDroid-keys-backup\` |

Ключ создан 2026-11-29, RSA 4096, срок 10 000 дней. Им подписываются все
релизы начиная с 0.1.9. Потеря ключа = невозможность обновлять установленные
приложения; бэкап обязателен.

## Локальная сборка

`keystore.properties` в корне репозитория (в `.gitignore`) читается
`app/build.gradle.kts`:

```properties
storeFile=F:/My Projects/AgentDroid-keys/agentdroid-release.jks
storePassword=...
keyAlias=agentdroid
keyPassword=...
```

```powershell
./gradlew.bat assembleRelease
# проверка подписи
& "$env:ANDROID_HOME\build-tools\36.0.0\apksigner.bat" verify --print-certs `
  app/build/outputs/apk/release/app-release.apk
```

Без `keystore.properties` release собирается с debug-ключом (для контрибьюторов
и fork-PR).

## CI

GitHub Actions secrets репозитория:

| Secret | Значение |
|--------|----------|
| `ANDROID_KEYSTORE_BASE64` | keystore, base64 одной строкой |
| `ANDROID_KEYSTORE_PASSWORD` | store password |
| `ANDROID_KEY_ALIAS` | `agentdroid` |
| `ANDROID_KEY_PASSWORD` | key password |

Шаг `Configure release signing` в `.github/workflows/ci.yml` декодирует
keystore во временный файл и пишет `keystore.properties`; если секрета нет,
сборка честно падает обратно на debug-ключ. Шаг `Verify release APK signature`
печатает сертификат в лог.

## Смена подписи

Подпись 0.1.0–0.1.8 (debug) отличается от release-ключа, поэтому обновление
поверх старой установки невозможно: `adb uninstall app.agentdroid`, затем
установка 0.1.9+. Данные приложения при удалении теряются.

## Ротация

Новый ключ означает новую подпись и ещё один обязательный uninstall у всех.
Делать только при компрометации. Старый ключ и его пароль хранить, пока живы
установки, подписанные им.

## Проверено

- 2026-11-29, CI run [46293161916](https://github.com/vvirei333/AgentDroid/actions/runs/46293161916):
  `Configure release signing` и `Verify release APK signature` зелёные, артефакт
  подписан сертификатом `SHA-256 17979766cb23d27d43e0ea96a8631169d64ea6976779f0d432a9cccbe5d6013e`
  (тот же, что у локальной сборки).
- Локально: `assembleRelease` + `apksigner verify` — тот же отпечаток.
- На Redmi 10C release APK не устанавливался: подпись отличается от 0.1.8,
  потребуется uninstall (данные приложения будут удалены).
