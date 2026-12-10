# DB-Sicherungskonzept (Entwurf 2026-12-10)

## Ausgangslage
- Production: PostgreSQL 17 im Container `gw2-production-postgres-1` auf dem Oracle-Server. Größe 68 MB, davon `items` 29 MB, `tp_order_books` 8 MB.
- Heute gilt UD-016: Die DB ist ein Cache, den man wegwerfen kann. Alles lässt sich wieder von der GW2-API holen.
- In der DB liegen **keine API-Keys**, nur die Account-GUID, der Anzeigename und Spieldaten. Das passt zum Bedrohungsmodell: Die Daten sind wenig wert.
- Freier Platz auf dem Oracle-Server: 8,5 GB (81 % belegt).

## Was (Umfang)
- **Ganze Datenbank** per `pg_dump -Fc`. Der Dump ist komprimiert, geschätzt 10–15 MB. Bei dieser Größe lohnt sich kein Aussortieren.
- **Vorher zu entscheiden:** Welche Daten sind „nicht mehr wegwerfbar“? Das ist der Auslöser, um UD-016 zu ändern. Kandidaten:
  - Preis- und Orderbuch-Historie, falls wir sie über Zeit sammeln. Vergangene Preise lassen sich nicht neu holen.
  - Einstellungen und Favoriten der Nutzer, sobald sie serverseitig liegen.
- Die Konfiguration ist nicht Teil der Sicherung. `.env` und die Compose-Dateien liegen im Repo bzw. im Setup-Ordner.

## Wie oft und wie lange aufbewahren
| Stufe | Wann | Wo | Aufbewahrung |
|---|---|---|---|
| 1 | täglich 04:00 (Server-Zeit) | Oracle: `/home/ubuntu/gw2-backup/` | 7 Tage |
| 2 | täglich, sobald der PC läuft | PC: zweite Platte `H:\GW2-Backup\daily` (Samsung SSD, getrennt von C:) | 30 Tage |
| 3 | wöchentlich, sonntags | USB-Platte `F:\GW2-Backup\weekly` (Seagate Portable) | 12 Wochen |
| 4 (optional) | monatlich | Google Drive, Ordner `GW2-Backup` | 12 Monate |

Damit liegen die Daten an drei Orten: auf dem Server, auf dem PC und extern.

Zu Google Drive: Es sind keine Keys in der DB. Verschlüsseln ist trotzdem billig, zum Beispiel mit `7z -p`. Das Passwort liegt dann nur lokal. Ich empfehle es, weil Spielstände und Account-Namen drin sind.

## Wer
- **Automatisch:**
  - Ein Cron-Job auf Oracle erstellt den Dump (Stufe 1).
  - Eine Windows-Aufgabe auf dem PC holt den Dump per `scp` ab und verteilt ihn (Stufen 2–4). Für die Abholung gibt es einen eigenen SSH-Key, der nur lesen darf.
- **Supervisor (ich):** prüft in der täglichen Routine die Zeile im Backup-Log (Datum, Größe, Prüfsumme) und meldet Lücken.
- **Owner:**
  - Der Owner schließt die USB-Platte an.
  - Fehlt die wöchentliche Kopie zwei Wochen lang, bekommt der Owner eine Erinnerung.

## Prüfen, ob die Sicherung funktioniert
1. **Bei jedem Lauf:**
   - `pg_restore --list` auf den Dump. Das zeigt, ob die Datei lesbar und vollständig ist.
   - Die Größe darf nicht um mehr als 50 % vom Vortag abweichen.
   - Die Prüfsumme wird im Log notiert.
2. **Monatlich (automatisch):**
   - Den neuesten Dump in einen Wegwerf-Postgres-Container auf dem PC zurückspielen.
   - Die Zeilenzahlen der wichtigsten Tabellen mit den Werten vom Tag des Dumps vergleichen: items, recipes, account_registry, tp_order_books.
   - Das Ergebnis kommt ins Log, danach wird der Container gelöscht.
3. **Halbjährlich (manuell, ca. 30 min):**
   - Vollständige Wiederherstellungsprobe: lokalen Stack aus dem Dump starten und die Seite mit dem Owner-Account öffnen.
   - Die Zeit messen. Ziel: weniger als 1 Stunde von „DB weg“ bis „Seite läuft“.
   - Die Anleitung dabei nachziehen.
4. **Notfall-Anleitung:** `docs/runbooks/db-restore.md` (neu). Sie enthält die Schritte, die Befehle und wo die Dumps liegen.

## Umsetzung (Vorschlag, 2 kleine Stories, wenn der Owner zustimmt)
1. **Ops:** Dump-Skript und Cron-Job auf Oracle, mit Aufbewahrung und Log, dazu die Restore-Anleitung.
2. **Lokal:** Windows-Aufgabe zum Abholen und Verteilen (H:, F:, optional Drive) sowie der monatliche Probe-Restore. UD-016 wird angepasst: „Cache, aber gesichert; nicht wegwerfbare Tabellen: …“.

## Owner-Entscheidung 2026-12-10
- Das Konzept und Google Drive sind ok. **Eingerichtet wird am Sonntag, 2026-12-13.**
- „Nicht wegwerfbar“ heißt: alles zur Forge, was nicht in wenigen Minuten von der GW2-API kommt, also die Daten, die wir fast von Hand aus dem Wiki geholt haben. TP-Preise und normale Rezepte zählen nicht dazu.
- **Ergebnis der Prüfung:** Diese Daten liegen **nicht in der DB**, sondern im Git-Repo, also schon auf GitHub. Dazu gehören `catalog.json` und `backend/tools/mystic-forge/source/*` (verified-corrections, verified-acquisition, acquisition-pages.json.gz usw.). Die DB enthält nur Forge-Ableitungen aus der API (`items.no_mystic_forge`).
- **Echte Lücke:** `target/supervision/forge-check/` (7,7 MB) ist gitignored und liegt nur lokal. Dort sind die Rohergebnisse der Agenten-Prüfungen, die Anweisungen und die Skripte.
- **Angepasster Umfang:**
  1. Das Git-Repo ist durch GitHub gesichert, die lokale Kopie zusätzlich durch die Stufen 2–4.
  2. `target/supervision/forge-check/` und `target/supervision/*.md` kommen mit in die Stufen 2–4: täglich H:, wöchentlich F:, monatlich Drive.
  3. Den DB-Dump behalten wir trotzdem, weil er billig ist. Er ist für einen schnellen Neustart gedacht, nicht als einzige Quelle.

## Abschluss 2026-12-10
Der Owner hat entschieden, dass es **kein DB-Sicherungskonzept** gibt. UD-016 bleibt: Die DB ist ein Cache, den man wegwerfen kann. Die Forge-Daten, die nicht wegwerfbar sind, liegen im Git-Repo. Die Arbeitsdaten der Prüfung liegen in diesem Archivordner.
