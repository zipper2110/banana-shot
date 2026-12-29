# BananaShot 2.1.0

## Die Erkennung findet mehr Punkte

![Weitere Optionen im Tab Erkennen: die Zeit vor und nach dem Ballwechsel, Nach verpassten Punkten suchen und GPU verwenden](options.png)

Die Erkennung schaut jetzt ein zweites Mal in die Lücken zwischen den gefundenen Punkten. In unseren Tests findet sie jetzt etwa 99 % der Punkte. Einige davon zeigt sie als mögliche Punkte, und du entscheidest.

Der zweite Blick braucht mehr Zeit. Für einen schnelleren Lauf mit weniger Genauigkeit öffnest du im Tab Erkennen **Weitere Optionen** und schaltest **Nach verpassten Punkten suchen** aus.

## Sie kann deine Grafikkarte nutzen

![Ein Tennisball über einem leuchtenden Computerchip](gpu.png)

Unter Windows und auf dem Mac kann die Erkennung jetzt auf der Grafikkarte laufen. In unseren Tests brauchte sie etwa 50 % weniger Zeit. Wenn die Grafikkarte nicht gut funktioniert, nutzt die App den Prozessor.

## Wer aufschlägt, und von welcher Seite

Die Erkennung liest den Aufschläger und die Aufschlagseite jetzt in viel mehr Punkten. In unseren Tests findet sie den Aufschläger jetzt in etwa 98 % der Punkte, in 2.0.0 waren es etwa 65 %. Wenn der Aufschlag nicht zum Spielstand passt, zeigt dir die Durchsicht, wo der Fehler liegen kann.

## Jeder Punkt als eigenes Video

Du willst das Video in einem anderen Editor fertig machen? Wähle im Tab Export **Nur Punkte** oder **Nur Favoriten**, klicke auf den Pfeil neben **Export starten** und wähle **Punkte als einzelne Videos exportieren**. Jeder Punkt wird eine eigene Datei, mit der Spielstandsanzeige und den Kommentaren, wenn sie an sind.

## Verschiedene Videodateien in einem Match

Danach haben unsere Nutzer gefragt. Die Videodateien eines Matches können jetzt eine andere Bildrate (zum Beispiel 30 und 50 fps), anderen Ton oder keinen Ton haben. Der Export kann die höchste Bildrate der Dateien verwenden. Wenn eine Datei eine andere Bildgröße, Drehung oder ein anderes Videoformat hat, sagt dir die App, welche.

Solche Videodateien haben wir selbst nicht. Wenn du welche hast, probiere sie bitte aus und sag uns, wie es klappt: Öffne **Mehr**, dann **Kontakt**, und klicke auf **Feedback senden**.

## Kleine Verbesserungen und Korrekturen

- In Farben und Ausschnitt zeigt die Fortschrittsleiste jetzt nur den getrimmten Teil des Videos, wie im Tab Punkte.
- Export-Vorschau: Du kannst das Fenster größer machen, es zeigt die Nummer des Punkts, der gerade läuft, und **Zum Punkt** öffnet diesen Punkt im Tab Punkte.
- Projekte anderer Sportarten haben den Tab Erkennen nicht mehr. Es tut uns leid, dass es so aussah, als könnte die Erkennung auch mit anderen Sportarten funktionieren. Sie ist nur für Tennis, und leider können wir sie im Moment für andere Sportarten nicht anbieten.
- **Weitere Optionen** im Tab Erkennen: die Zeit vor und nach jedem Ballwechsel, **Nach verpassten Punkten suchen** und **GPU verwenden**. Wenn du neu in der App bist, beginnt jeder Punkt 0,5 s vor dem Ballwechsel.
- Die Zeit auf der Schaltfläche **Erkennung starten** ändert sich mit deiner Auswahl.
- Wenn eine Erkennung schlecht läuft, kann die App dich fragen, was schiefging. Nichts wird gesendet, bevor du auf **Senden** klickst.
- Windows: Wenn eine Datei der Erkennung fehlt, sagt dir die App, welche, und was du tun kannst.
- Durchsicht: Der Stern und die Taste A markieren einen Punkt als Favoriten, wie im Tab Punkte. Wenn alle Punkte durchgesehen sind, kannst du die Durchsicht beenden, und die möglichen Punkte bleiben gespeichert.
- Durchsicht: Ein Klick auf einen Gewinner bei einem möglichen Punkt macht ihn jetzt zu einem Punkt mit diesem Gewinner. Vorher ging der Klick an den Punkt davor.
- Die Restzeit einer Erkennung ist näher an der echten Zeit, und der Fortschrittsbalken geht nicht mehr zurück.
- Wenn du ein Video zuschneidest, das du mit dem Handy hochkant aufgenommen hast, schneidet der Zuschnitt jetzt den richtigen Teil des Bildes aus, in der Vorschau und im Export.
- Videos mit Punkten, die die Erkennung gefunden hat, haben jetzt ein kleines BananaShot-Wasserzeichen. So finden mehr Leute die App. Du kannst es jederzeit kostenlos in den **Einstellungen der Spielstandsanzeige** ausschalten.
