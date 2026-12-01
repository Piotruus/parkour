# LobbyParkour

Plugin parkoura na lobby (Paper 1.21.x, Java 21) z topką czasu i placeholderami PlaceholderAPI.

## Budowanie
Potrzebujesz JDK 21 i Maven:

    mvn clean package

Gotowy plik: `target/LobbyParkour.jar` -> wrzuć do `plugins/`.
Wymagane: **PlaceholderAPI** (do hologramów/tablic). Baza: wbudowany SQLite (`plugins/LobbyParkour/parkour.db`).

## Konfiguracja toru (jako admin, uprawnienie `parkour.admin`)
1. Stań na płycie startowej: `/parkour setstart`
2. Stań na płycie mety: `/parkour setend`
3. Stań na każdym checkpoincie po kolei: `/parkour addcheckpoint`
4. (opcjonalnie) miejsce powrotu po biegu: `/parkour setlobby`
5. `/parkour info` pokazuje status.

Start/checkpointy/meta działają na bloku, na którym stoisz (najlepiej płyta naciskowa).
Checkpointy trzeba zaliczać po kolei, a meta działa dopiero po zaliczeniu wszystkich.

## Przebieg biegu
- Wejście na start: gracz dostaje 3 itemy (ostatni checkpoint, restart, zakończ), a na action barze
  widzi `Czas: 28s 298ms ⌛ Punkt: 1/4`. Ekwipunek jest zapisywany na dysk i zwracany po biegu
  (także po crashu serwera).
- Spadek (poniżej toru / w lawie) = powrót na ostatni checkpoint.
- Przerwanie biegu: latanie, elytra, zmiana trybu na creative/spectator, zewnętrzna teleportacja, wyjście z serwera.

## Placeholdery (`%parkour_...%`)
`[kat]` = `seasonal` | `daily` | `weekly` | `monthly`. Bez `[kat]` używana jest zakładka wybrana przez gracza.

| Placeholder | Opis |
|---|---|
| `%parkour_top_name_<1-10>[_kat]%` | nick na miejscu |
| `%parkour_top_time_<1-10>[_kat]%` | czas na miejscu (`60s 49ms`) |
| `%parkour_top_line_<1-10>[_kat]%` | gotowa linia z kolorami: `1. Nick (60s 49ms)` |
| `%parkour_position[_kat]%` | pozycja gracza (lub `–`) |
| `%parkour_besttime[_kat]%` | najlepszy czas gracza |
| `%parkour_reset[_kat]%` | `21 dni, 0 godz., 22 min.` |
| `%parkour_category%` | nazwa wybranej zakładki |
| `%parkour_tabs%` | `Sezonowa | Dzienna | Tygodniowa | Miesięczna` (wybrana na zielono) |
| `%parkour_tab_<kat>%` | pojedyncza zakładka |
| `%parkour_time%` | aktualny czas biegu |
| `%parkour_checkpoint%` / `%parkour_checkpoints%` | zaliczone / wszystkie checkpointy |
| `%parkour_running%` | true/false |

### Przykład hologramu (jak na screenie)
    &e&lTOPKA CZASU PARKOURA
    %parkour_top_line_1%
    ...
    %parkour_top_line_10%
    &7Twoja pozycja: %parkour_position%
    &7Reset topki za: &e%parkour_reset%
    %parkour_tabs%

Przełączanie zakładek: gracz używa `/parkour category <seasonal|daily|weekly|monthly>`. Kliknięcie
wymaga pluginu, który potrafi wykonać komendę gracza po kliknięciu (np. menu/NPC) - sprawdź w jego dokumentacji.
Placeholdery bez `[kat]` pokażą topkę wybraną przez danego gracza. Wersje ze stałą kategorią,
np. `%parkour_top_line_1_daily%`, działają zawsze.

### FancyHolograms (MiniMessage) - użyj placeholdera bez kolorów
`%parkour_top_entry_<1-10>[_kat]%` zwraca `Nick (60s 49ms)` lub `---`.

## Komendy
Gracze: `/parkour top [kat]`, `/parkour category <kat>`, `/parkour best`, `/parkour leave`
Admin: `setstart`, `setend`, `setlobby`, `addcheckpoint`, `removecheckpoint <nr>`, `listcheckpoints`,
`clearcheckpoints`, `reset <kat|all>`, `delete <gracz>`, `season <dni>`, `info`, `reload`

## Resety i nagrody
- Dzienna / tygodniowa (od poniedziałku) / miesięczna resetują się automatycznie o północy
  (strefa `settings.timezone`). Sezonowa po `season.length-days` dniach (lub `/parkour season <dni>`).
- Nagrody za top przy resecie i za każde ukończenie: sekcja `rewards` w `config.yml` (komendy z konsoli).

## Współpraca z DeluxeHub
- Itemy DeluxeHub (selektor trybów, player hider, własne itemy) znikają na czas biegu i wracają po jego zakończeniu
  (meta, "Zakończ parkoura", /parkour leave, wyjście z serwera, teleportacja, restart serwera).
- Double jump z DeluxeHub jest blokowany na czas biegu (plugin wymusza brak latania). Dla pewności możesz też
  wyłączyć go w config.yml DeluxeHub (sekcja Double_Jump / double_jump -> Enabled: false), jeśli nie jest Ci potrzebny.
- Komendy w rodzaju /lobby czy /spawn przerywają bieg (to teleportacja z zewnątrz) i zwracają ekwipunek.
