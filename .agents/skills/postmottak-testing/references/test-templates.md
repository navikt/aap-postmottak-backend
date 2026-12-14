# Testmaler

Bruk AssertJ (`assertThat`) for nye asserter. I API-tester med JSON-svar, bruk
`DefaultJsonMapper.fromJson<SvarDto>(svar.body())` og sammenlign de typede feltene direkte.

## 1. Stegtest uten database eller mocks

Test `utfør` på selve steget. Gjenbruk et repository i minnet fra `lib-test`, eller lag en liten implementasjon som lagrer det steget trenger. Gi steget en fake gateway med et fast svar. Eksemplet bruker plassholdernavn:

Opprett testdata med et kall fra hver testmetode, ikke i klassefelt eller `@BeforeEach`.
En oppsettshjelper skal returnere nye data ved hvert kall. Bruk returverdiene lokalt og send dem
eksplisitt til andre hjelpere. Repository-objekter kan deles når hver test bruker egne id-er.
Se `flyt/src/test/kotlin/no/nav/aap/postmottak/forretningsflyt/steg/under18/OpprettUnder18DokumentbehandlingerStegTest.kt`.
Behold domenenavn i lokale variabler: `behandlingId`, ikke `id`, og `informasjonskrav`, ikke `krav`.

Hver steg- eller in-memory-test skal ha én oppførsel som mål. Skill aldersregler fra
retry-logikk i dokumentsteget. Flere asserter kan beskrive samme oppførsel; del testen når
den tester uavhengige regler. Tunge flyttester kan fortsatt dekke hele forløp.

Korte tester med input og ett forventet resultat egner seg for parametrisering.
Bruk en tabell med testtilfeller fremfor nesten like testmetoder, som i `Under18AldersgruppeTest`.
Hver rad blir en egen testkjøring. Ikke bruk dette mønsteret til å gjenta tunge flyttester.

```kotlin
@Test
fun `lagrer bare én vurdering når steget kjører på nytt`() {
    val repo = VurderingerIMinnet()
    val steg = MittSteg(repo, FakeGateway(svar = godkjent))

    repeat(2) { assertThat(steg.utfør(kontekst)).isEqualTo(Fullført) }

    assertThat(repo.hentVurderinger(kontekst.behandlingId)).containsExactly(godkjent)
}
```

For «trenger manuell behandling» asserter du `isInstanceOf(FantAvklaringsbehov::class.java)` og leser definisjonen med `(resultat.transisjon() as FunnetAvklaringsbehov).avklaringsbehov()`. For å teste ny kjøring etter en løsning lagrer du vurderingen (eller kjører løseren, mal 2) og kaller `utfør` på nytt.

## 2. Løsertest, fake-først

Registrer testavhengighetene for løseren og sjekk hva den lagrer:

```kotlin
AvklarSakLøser.konstruer(repositoryProvider, gatewayProvider).løs(
    AvklaringsbehovKontekst(Bruker("Z999999"), kontekst),
    AvklarSaksnummerLøsning(saksnummer = "S-1", journalposttittel = "Søknad om AAP"),
)
val vurdering = repositoryProvider.provide<SaksnummerRepository>().hentSakVurdering(behandlingId)
assertThat(vurdering?.saksnummer).isEqualTo("S-1")
```

Validering i løsere er stort sett `require(...)`: test avvist input med `assertThrows<IllegalArgumentException> { ... }` og assert at ingenting ble lagret.

## 3. Repository-test

Mønster fra `repository/src/test/.../BehandlingRepositoryImplTest.kt` og `SaksnummerRepositoryImplTest.kt`:

```kotlin
class MinRepositoryImplTest {
    private lateinit var dataSource: TestDataSource
    @BeforeEach fun setup() { dataSource = TestDataSource() }
    @AfterEach fun tearDown() = dataSource.close()

    @Test
    fun `lagrer, henter og kopierer vurdering`() {
        dataSource.transaction { connection ->
            val behandlingRepository = BehandlingRepositoryImpl(connection)
            val repository = MinRepositoryImpl(connection)
            val fra = behandlingRepository.opprettBehandling(JournalpostId(1), TypeBehandling.Journalføring)
            val til = behandlingRepository.opprettBehandling(JournalpostId(1), TypeBehandling.DokumentHåndtering)

            repository.lagre(fra, MinVurdering(...))
            repository.kopier(fra, til)

            assertThat(repository.hentHvisEksisterer(til)).isEqualTo(repository.hentHvisEksisterer(fra))
        }
    }
}
```

Dekk: lagre to ganger (bare den siste er aktiv), `kopier` og en behandling uten data (`null`).

## 4. Kafka-topologitest mot en ekte database

Kjører den ekte `JoarkKafkaHandler`-topologien med en `TopologyTestDriver` (ingen broker) og ekte repositorier. Den eksisterende `JoarkKafkaHandlerTest` gjør det samme med mockede repositorier.

```kotlin
@Fakes
class MinKafkaTest {
    private lateinit var dataSource: TestDataSource
    private val gatewayProvider = defaultGatewayProvider { register<FakeUnleash>() }
    private val config = StreamsConfig(
        applicationId = "postmottak-test",
        brokers = "localhost:9092", // blir aldri kontaktet, men TopologyTestDriver avviser tom verdi
        ssl = SslConfig(truststorePath = "", keystorePath = "", credstorePsw = ""),
        schemaRegistry = SchemaRegistryConfig(url = "mock://postmottak-test", user = "", password = ""),
    )

    @BeforeEach fun setup() { dataSource = TestDataSource() }
    @AfterEach fun tearDown() = dataSource.close()

    @Test
    fun `ny AAP-journalpost gir vurderingsjobb`() {
        val journalpostId = TestJournalposter.digitalSøknad().journalpostId()

        val handler = JoarkKafkaHandler(config, dataSource, postgresRepositoryRegistry, gatewayProvider)
        TopologyTestDriver(handler.topology, config.streamsProperties()).use { driver ->
            driver.createInputTopic(JOARK_TOPIC, Serdes.String().serializer(), JournalfoeringHendelseAvro(config).avroserdes.serializer())
                .pipeInput("key", JournalfoeringHendelseRecord.newBuilder().apply {
                    hendelsesId = "1"; versjon = 1; hendelsesType = "JournalpostMottatt"
                    this.journalpostId = journalpostId.referanse
                    temaGammelt = "AAP"; temaNytt = "AAP"; journalpostStatus = "MOTTATT"
                    mottaksKanal = "NAV_NO"; kanalReferanseId = ""; behandlingstema = ""
                }.build())
        }

        // Ren SQL: FlytJobbRepository.hentJobber* virker bare etter at en Motor har registrert jobbtypene.
        val jobbtyper = dataSource.transaction { connection ->
            connection.queryList("SELECT type FROM jobb WHERE sak_id = ?") {
                setParams { setLong(1, journalpostId.referanse) }
                setRowMapper { it.getString("type") }
            }
        }
        assertThat(jobbtyper).containsExactly(VurderRelevantDokumentForAAPJobbUtfører.type)
    }
}
```

Alle felt i `JournalfoeringHendelseRecord` uten standardverdi må settes før `build()`.

## 5. Motorjobbkjede (jobbene kjører for ekte, ingen Kafka)

Mønster fra `fordeler/arena/ArenaOppgaveFlytTest.kt`. Én motor og én database per klasse:

```kotlin
@Fakes
class MinJobbkjedeTest : WithDependencies {
    companion object {
        private val gatewayProvider = defaultGatewayProvider { register<FakeUnleash>() }
        private lateinit var dataSource: TestDataSource
        private lateinit var motor: Motor
        private lateinit var util: TestUtil

        @JvmStatic @BeforeAll
        fun beforeAll() {
            dataSource = TestDataSource()
            motor = Motor(dataSource = dataSource, antallKammer = 2, jobber = ProsesseringsJobber.alle(),
                repositoryRegistry = postgresRepositoryRegistry, gatewayProvider = gatewayProvider)
            motor.start()
            util = TestUtil(dataSource, ProsesseringsJobber.alle().filter { it.cron != null }.map { it.type })
        }

        @JvmStatic @AfterAll
        fun afterAll() { motor.stop(); dataSource.close() }
    }

    @Test
    fun `digital søknad fra person med Kelvin-sak går helautomatisk gjennom alle tre behandlinger`() {
        val person = TestPersoner.leggTil { kelvinSak = TestKelvinSak() }
        val journalpostId = TestJournalposter.leggTil { this.person = person; digitalSøknad() }.journalpostId()

        dataSource.transaction { connection ->
            FlytJobbRepository(connection).leggTil(
                JobbInput(VurderRelevantDokumentForAAPJobbUtfører).forSak(journalpostId.referanse).medJournalpostId(journalpostId)
            )
        }
        util.ventPåSvar(journalpostId.referanse, maxTid = 30)   // returnerer stille ved timeout!

        val behandlinger = dataSource.transaction { connection ->
            postgresRepositoryRegistry.provider(connection).provide<BehandlingRepository>().hentAlleBehandlingerForJournalpost(journalpostId)
        }
        assertThat(behandlinger.map { it.typeBehandling }).containsExactlyInAnyOrder(
            TypeBehandling.Fordeling, TypeBehandling.Journalføring, TypeBehandling.DokumentHåndtering)
        assertThat(behandlinger).allSatisfy { assertThat(it.status()).isEqualTo(Status.AVSLUTTET) }
        // Ingen KLAR- eller FEILET-jobber igjen for journalposten (FEILET ville ellers gått ubemerket hen):
        assertThat(dataSource.transaction { FlytJobbRepository(it).hentJobberForSak(journalpostId.referanse) }).isEmpty()
    }
}
```

Databasen deles av alle testene i klassen, så bruk nye journalposter per test (eller tøm tabellene i `@AfterEach` slik `Flyttest` gjør).

## 6. Nytt Flyttest-scenario (går på tvers av behandlinger, avklaringsbehov, vent eller Kafka)

Legg til en metode i `flyt/src/test/kotlin/no/nav/aap/postmottak/flyt/Flyttest.kt` i stedet for å lage en ny klasse: den har allerede Postgres, Kafka, en motor, en stream og hjelpere (`leggJournalpostPåKafka`, `triggProsesserBehandling`, `opprettJournalføringsBehandling`, `alleBehandlingerForJournalpost`, `hentBehandling`, `prøv`, og extension-funksjonene `Behandling.løsAvklaringsBehov / sjekkÅpentAvklaringsbehov / verifiserErPåVent / verifiserIkkePåVent`). Tabellene tømmes etter hver test.

```kotlin
@Test
fun `papirsøknad går gjennom tema, sak og digitalisering`() {
    val journalpostId = TestJournalposter.papirsøknad().journalpostId()
    leggJournalpostPåKafka { this.journalpostId = journalpostId.referanse }

    val journalføring = prøv { alleBehandlingerForJournalpost(journalpostId).first { it.typeBehandling == TypeBehandling.Journalføring } }!!
    util.ventPåSvar(journalpostId.referanse, journalføring.id.id)

    journalføring
        .sjekkÅpentAvklaringsbehov(Definisjon.AVKLAR_TEMA)
        .løsAvklaringsBehov(AvklarTemaLøsning(skalTilAap = true))     // løser via AvklaringsbehovHendelseHåndterer, venter deretter på jobbene
        .løsAvklaringsBehov(AvklarSaksnummerLøsning(saksnummer = "123"))

    val dokument = prøv { alleBehandlingerForJournalpost(journalpostId).first { it.typeBehandling == TypeBehandling.DokumentHåndtering } }!!
    dokument.sjekkÅpentAvklaringsbehov(Definisjon.DIGITALISER_DOKUMENT)
}
```

Merknader:
- `løsAvklaringsBehov` bruker behandlingens gjeldende `versjon`. Lenk på returverdien, som er den lastede behandlingen på nytt.
- For å endre en feature toggle i én test bruker du mønsteret `TemaFlytUnleash` (et delegerende objekt med et `@Volatile`-felt) og tilbakestiller det i `finally`.
- For å simulere en endring i Joark midt i testen kaller du `TestJournalposter.leggTil { journalpostId = <samme id>; ... }` på nytt: det overskriver faken.
- Kjør den alene først: `run-tests.sh flyt 'no.nav.aap.postmottak.flyt.Flyttest.<metodenavn>'`, og les deretter `flyt-trace.sh flyt`.

## 7. Eldre mock-baserte tester

Noen eksisterende tester bruker `mockk`. Ikke kopier denne stilen til nye tester: bruk repositorier i minnet, fakes eller ekte repositorier. Mock bare når oppførselen ikke med rimelighet kan testes med en fake.
