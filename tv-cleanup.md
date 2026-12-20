# Чистка Sony BRAVIA BF1 (Google TV, Android 12) — 20.12.2026

Подключение: телефон → приложение «Remote ADB Shell» → 192.168.0.68:5555.
На ТВ включено «Для разработчиков → Отладка по USB» (работает и по сети).

## Отключено (21) — `pm disable-user --user 0`

| Пакет | Что это |
|---|---|
| tv.samba.ssm | Samba TV — распознавание того, что на экране (ACR) |
| com.sony.dtv.promos | My BRAVIA — рекламные подборки |
| com.sony.dtv.sonyselect | Sony Select — продвигаемые приложения |
| com.sony.dtv.interactivetvutil | Интерактивное ТВ (связано с Samba) |
| com.sony.dtv.interactivetvutil.output | То же |
| com.sony.dtv.demosupport | Демо-режим магазина |
| com.sony.dtv.demosystemsupport | Демо-режим магазина |
| com.sony.dtv.multiscreendemo | Демо-режим магазина |
| com.sony.dtv.ecodashboard | Эко-панель |
| com.sony.dtv.smarthelp | Справка Sony |
| com.sony.dtv.helpguidecontents | Справка Sony |
| com.sony.dtv.airplayapp | AirPlay |
| com.google.android.videos | Play Фильмы |
| com.google.android.feedback | Отзывы в Google |
| com.google.android.youtube.tvmusic | YouTube Music |
| com.google.android.apps.tv.dreamx | Заставка Google TV |
| com.google.android.play.games | Play Игры |
| com.android.printspooler | Печать |
| com.amazon.amazonvideo.livingroom | Prime Video |
| com.netflix.ninja | Netflix |
| com.netflix.tokenmanager | Netflix (служебный) |

## Удалено (7) — `pm uninstall`, вернуть только через Google Play

Disney+, ARD Mediathek, ZDF, Joyn, Arte, Crunchyroll, PlayStation Remote Play.

## Повторить отключение (например, после обновления прошивки)

```
for p in tv.samba.ssm com.sony.dtv.promos com.sony.dtv.sonyselect com.sony.dtv.interactivetvutil com.sony.dtv.interactivetvutil.output com.sony.dtv.demosupport com.sony.dtv.demosystemsupport com.sony.dtv.multiscreendemo com.sony.dtv.ecodashboard com.sony.dtv.smarthelp com.sony.dtv.helpguidecontents com.sony.dtv.airplayapp com.google.android.videos com.google.android.feedback com.google.android.youtube.tvmusic com.google.android.apps.tv.dreamx com.google.android.play.games com.android.printspooler com.amazon.amazonvideo.livingroom com.netflix.ninja com.netflix.tokenmanager; do echo "$p: $(pm disable-user --user 0 $p 2>&1)"; done
```

## Вернуть всё отключённое

Та же команда, но вместо `pm disable-user --user 0 $p` — `pm enable $p`.
Вернуть одно приложение: `pm enable <пакет>`.

## Не трогать

Настройки (com.android.tv.settings), Play Маркет (com.android.vending), сервисы Google (gms, gsf),
входы и тюнеры (tvinput.*), пульт (remote.service, keyevent), голос (katniss, voicesearch),
трансляция (mediatek.dialservice), обновления (systemupdater, gaus.updatecenter), YouTube.
Главный экран Google TV (launcherx) — менять только вместе с новой оболочкой.
