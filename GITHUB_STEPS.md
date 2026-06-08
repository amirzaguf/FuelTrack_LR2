# Загрузка FuelTrack LR2 на GitHub

## Простой способ через Android Studio

1. На GitHub создать новый репозиторий:

```text
FuelTrack_LR2
```

2. В Android Studio открыть проект `FuelTrack_LR2`.
3. Открыть `VCS → Enable Version Control Integration → Git`.
4. Открыть вкладку `Commit`.
5. Отметить файлы проекта.
6. В сообщении коммита написать:

```text
Initial commit: FuelTrack LR2
```

7. Нажать `Commit`.
8. Открыть `Terminal` и выполнить:

```bash
git branch -M main
git remote add origin https://github.com/USERNAME/FuelTrack_LR2.git
git push -u origin main
```

Если `origin` уже существует:

```bash
git remote set-url origin https://github.com/USERNAME/FuelTrack_LR2.git
git push -u origin main
```
