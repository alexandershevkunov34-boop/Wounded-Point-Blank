# Point Blank Euphoria (Fabric 1.21.1)

## Сборка на GitHub
1. Создай пустой репозиторий на github.com.
2. В папке проекта (где лежит build.gradle):

       git init -b main
       git add .
       git commit -m "pb-euphoria"
       git remote add origin https://github.com/ЛОГИН/РЕПОЗИТОРИЙ.git
       git push -u origin main

3. Вкладка Actions → build → последний запуск → Artifacts → mod.

Gradle wrapper не нужен: нужную версию Gradle ставит сам workflow.
Локально: Java 21 и Gradle 8.12, команда `gradle build`, результат в build/libs.
