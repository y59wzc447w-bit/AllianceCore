# AllianceCore

Наш собственный Minecraft-плагин для Paper **1.21.11**.

## Команды
| Команда | Описание | Доступ |
|---|---|---|
| `/setspawn` | Установить общий спавн | OP / `alliancecore.setspawn` |
| `/spawn` | Телепортироваться на спавн | Все |
| `/sethome` | Установить один дом | Все |
| `/home` | Телепортироваться домой | Все |
| `/delhome` | Удалить дом | Все |

## Сборка
Нужен **JDK 21**. Открой проект в IntelliJ IDEA как Gradle-проект или запусти:

```bash
gradle build
```

JAR появится в `build/libs/AllianceCore-1.0.0.jar`.

## Установка
1. Скопируй JAR в папку сервера `plugins`.
2. Перезапусти Paper.
3. В игре от OP выполни `/setspawn`.

Конфигурация и сохранённые координаты находятся в `plugins/AllianceCore/config.yml`.

## Автоматическая сборка
GitHub Actions собирает проект при каждом push и позволяет скачать готовый JAR в разделе **Actions → последний успешный запуск → Artifacts**.
