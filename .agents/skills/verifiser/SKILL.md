---
name: verifiser
description: Verifiser endringer i aap-postmottak-backend med målrettede tester, hele testsuiten og detekt. Bruk før du sier at en kodeendring er ferdig, og før en PR.
---

# Verifiser endringer i postmottak

Denne skillen gjelder `aap-postmottak-backend`. Ikke bruk testkommandoer eller modulnavn fra
`aap-behandlingsflyt`. Last `postmottak-testing` før du kjører tester.

1. Finn endrede filer, både på branchen og i arbeidskopien. Bruk basis-ref-en brukeren oppga,
   ellers `origin/main`. Ikke ta med uvedkommende filer som brukeren har liggende i arbeidskopien.
   Modulene er `app`, `api`, `flyt`, `repository`, `lib-test`, `klienter` og `kontrakt`.
   Rene dokumentasjonsendringer trenger ingen kjøring.
2. Kjør målrettede tester mens du arbeider. Bruk
   `.agents/skills/postmottak-testing/scripts/run-tests.sh <modul> '<testfilter>'`.
   Skriptet støtter flere filtre i samme kall. Test steg direkte med repositorier i minnet og fakes.
   Ved behov kan du kompilere med `./gradlew :<modul>:compileKotlin :<modul>:compileTestKotlin`.
   Sjekk duplikate Flyway-versjoner: `ls repository/src/main/resources/flyway | sed 's/__.*//' | sort | uniq -d`.
   Sjekk også versjonen mot oppdatert `main`: `git fetch origin main`, deretter
   `git ls-tree --name-only origin/main repository/src/main/resources/flyway/ | sed 's|.*/||; s/__.*//' | sort -V | tail -3`.
   Nye migreringer skal ha høyere versjon enn den siste der. Er versjonen tatt, ta neste ledige.
3. Kjør hele testsuiten én gang til slutt med `./gradlew test`. Smale tester erstatter ikke denne
   kjøringen: andre testklasser kan konstruere stegene og løserne du har endret.
   Behold Gradles konfigurasjonscache, up-to-date-sjekk og build-cache. Ikke bruk
   `--no-configuration-cache` eller tving ny kjøring av uendrede tester.
4. Kjør `./gradlew detekt`, som også kjøres i CI. Rett funn i koden du har endret.
   Skill eksisterende funn fra nye funn; ikke rydd uvedkommende kode for å få hele rapporten grønn.
5. Rapporter hva som faktisk er verifisert. Hvis en kommando feiler, oppgi feilen og skill mellom
   kodefeil, eksisterende funn og miljøproblemer. Ikke si at alle tester er grønne uten belegg.

## Docker og lange kjøringer

Hele suiten bruker Testcontainers for Postgres og Kafka og kan ta flere minutter. Gi kommandoen
lang ventetid, eller kjør den i bakgrunnen og hent resultatet når den er ferdig.
Bruk Colima-variablene i `README.md` ved behov. Ikke endre tester for å omgå et Docker-problem.

Les store flyttestlogger med
`.agents/skills/postmottak-testing/scripts/flyt-trace.sh flyt`, ikke hele XML-rapporten.
