package no.nav.aap.postmottak

import com.fasterxml.jackson.databind.DeserializationFeature
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.runBlocking
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.json.DefaultJsonMapper
import no.nav.aap.postmottak.api.faktagrunnlag.dokument.JournalposterRespons
import no.nav.aap.postmottak.api.faktagrunnlag.under18.BostedsadresseDto
import no.nav.aap.postmottak.api.faktagrunnlag.under18.ForeldreansvarDto
import no.nav.aap.postmottak.api.faktagrunnlag.under18.MatrikkeladresseDto
import no.nav.aap.postmottak.api.faktagrunnlag.under18.UkjentBostedDto
import no.nav.aap.postmottak.api.faktagrunnlag.under18.Under18Grunnlag
import no.nav.aap.postmottak.api.faktagrunnlag.under18.UtenlandskAdresseDto
import no.nav.aap.postmottak.api.faktagrunnlag.under18.VegadresseDto
import no.nav.aap.postmottak.api.flyt.BehandlingFlytOgTilstandDto
import no.nav.aap.postmottak.faktagrunnlag.register.PersonRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.gateway.Bostedsadresse
import no.nav.aap.postmottak.gateway.DokarkivGateway
import no.nav.aap.postmottak.gateway.ForelderUtenIdentifikator
import no.nav.aap.postmottak.gateway.Foreldreansvar
import no.nav.aap.postmottak.gateway.Matrikkeladresse
import no.nav.aap.postmottak.gateway.Navn
import no.nav.aap.postmottak.gateway.UkjentBosted
import no.nav.aap.postmottak.gateway.UtenlandskAdresse
import no.nav.aap.postmottak.gateway.Vegadresse
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandling
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingRepository
import no.nav.aap.postmottak.journalpostogbehandling.behandling.StegTilstand
import no.nav.aap.postmottak.journalpostogbehandling.flyt.StegStatus
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Journalpost
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.kontrakt.behandling.Status
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.steg.StegGruppe
import no.nav.aap.postmottak.kontrakt.steg.StegType
import no.nav.aap.postmottak.repository.postgresRepositoryRegistry
import no.nav.aap.postmottak.test.FakeServers
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.modell.TestPerson
import no.nav.aap.postmottak.test.modell.TestPersoner
import no.nav.aap.postmottak.under18.Under18Repository
import no.nav.aap.postmottak.under18.Under18SamtykkeVurdering
import no.nav.aap.postmottak.under18.Under18Søknadsgrunnlag
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.*
import kotlin.test.assertEquals

@Fakes
@Tag("db")
class ApiTest {

    companion object {
        private val postgres = postgreSQLContainer()
        private lateinit var port: Number

        private val dbConfig = DbConfig(
            url = postgres.jdbcUrl,
            username = postgres.username,
            password = postgres.password
        )

        // Starter server
        private val registre = postgresRepositoryRegistry
        private val gateways = defaultGatewayProvider()
        private val server = embeddedServer(Netty, port = 0) {
            server(dbConfig = dbConfig, registre, gateways)
        }

        @JvmStatic
        @BeforeAll
        fun beforeall() {
            server.start()
            port =
                runBlocking { server.engine.resolvedConnectors().first { it.type == ConnectorType.HTTP }.port }
        }

        @JvmStatic
        @AfterAll
        fun afterAll() {
            server.stop()
            postgres.close()
        }
    }

    @Test
    fun `foreldreansvar viser gjeldende opplysninger fra PDL`() {
        val forelder = TestPersoner.leggTil(
            TestPerson(
                navn = Navn("Kari", null, "Normann"),
                bostedsadresser = listOf(
                    Bostedsadresse(
                        coAdressenavn = "c/o Normann",
                        vegadresse = Vegadresse(
                            husnummer = "4",
                            husbokstav = "B",
                            adressenavn = "Testveien",
                            tilleggsnavn = "Huset",
                            postnummer = "0001"
                        ),
                    ),
                    Bostedsadresse(matrikkeladresse = Matrikkeladresse("Gården", "0002", "0301")),
                    Bostedsadresse(
                        utenlandskAdresse = UtenlandskAdresse(
                            adressenavnNummer = "Testgatan 2",
                            bygningEtasjeLeilighet = "Etasje 3",
                            postboksNummerNavn = "Postboks 4",
                            postkode = "12345",
                            bySted = "Stockholm",
                            regionDistriktOmraade = "Stockholm",
                            landkode = "SWE"
                        )
                    ),
                    Bostedsadresse(ukjentBosted = UkjentBosted("0301")),
                    Bostedsadresse(),
                ),
            )
        )
        val barn = TestPersoner.leggTil(
            TestPerson(
                foreldreansvar = listOf(
                    Foreldreansvar("mor", forelder.aktivIdent().identifikator, null, null)
                )
            )
        )
        val behandling = opprettUnder18ForPerson(barn)

        val første = hentForeldreansvar(behandling.referanse.referanse, "ForeldreansvarLeser").single()
        assertThat(første.ansvar).isEqualTo("mor")
        assertThat(første.navn?.fornavn).isEqualTo("Kari")
        assertThat(første.bostedsadresser).containsExactly(
            BostedsadresseDto("c/o Normann", VegadresseDto("4", "B", "Testveien", "Huset", "0001"), null, null, null),
            BostedsadresseDto(null, null, MatrikkeladresseDto("Gården", "0002", "0301"), null, null),
            BostedsadresseDto(
                coAdressenavn = null, vegadresse = null, matrikkeladresse = null,
                utenlandskAdresse = UtenlandskAdresseDto(
                    "Testgatan 2",
                    "Etasje 3",
                    "Postboks 4",
                    "12345",
                    "Stockholm",
                    "Stockholm",
                    "SWE"
                ),
                ukjentBosted = null
            ),
            BostedsadresseDto(null, null, null, null, UkjentBostedDto("0301")),
            BostedsadresseDto(null, null, null, null, null),
        )

        TestPersoner.leggTil(
            barn.copy(
                foreldreansvar = listOf(
                    Foreldreansvar("felles", forelder.aktivIdent().identifikator, null, null),
                    Foreldreansvar("felles", null, null, ForelderUtenIdentifikator(Navn("Per", null, "Normann"))),
                    Foreldreansvar("mor", null, forelder.aktivIdent().identifikator, null),
                )
            )
        )
        val andre = hentForeldreansvar(behandling.referanse.referanse, "ForeldreansvarLeser")
        assertThat(andre.map { it.ansvar }).containsExactly("felles", "felles")
        assertThat(andre.last().navn?.fornavn).isEqualTo("Per")
        initDatasource(dbConfig, SimpleMeterRegistry()).use { db ->
            val versjon = db.transaction(readOnly = true) {
                registre.provider(it).provide<BehandlingRepository>().hent(behandling.id).versjon
            }
            assertEquals(behandling.versjon, versjon)
        }
    }

    @Test
    fun `foreldreansvar skjuler personopplysninger når lesetilgang til forelder mangler`() {
        val forelder = TestPersoner.leggTil {}
        val forelderIdent = forelder.aktivIdent().identifikator
        val barn = TestPersoner.leggTil(
            TestPerson(
                foreldreansvar = listOf(
                    Foreldreansvar("far", forelderIdent, null, null)
                )
            )
        )
        val behandling = opprettUnder18ForPerson(barn)
        FakeServers.personerUtenLesetilgang.add(forelderIdent)
        try {
            val foreldreansvar = hentForeldreansvar(
                behandling.referanse.referanse, "BegrensetForeldreansvar$forelderIdent"
            )
            assertThat(foreldreansvar).containsExactly(ForeldreansvarDto("far", null, emptyList(), false))
        } finally {
            FakeServers.personerUtenLesetilgang.remove(forelderIdent)
        }
        FakeServers.journalposterUtenLesetilgang.add(behandling.journalpostId.referanse)
        try {
            val svar = HttpClient.newHttpClient().send(
                foreldreansvarForespørsel(behandling.referanse.referanse, "IngenForeldreansvarTilgang"),
                HttpResponse.BodyHandlers.discarding()
            )
            assertThat(svar.statusCode()).isEqualTo(403)
        } finally {
            FakeServers.journalposterUtenLesetilgang.remove(behandling.journalpostId.referanse)
        }
    }

    private fun opprettUnder18ForPerson(person: TestPerson): Behandling {
        val journalpost = TestJournalposter.leggTil { fnr = person.aktivIdent().identifikator }
        return initDatasource(dbConfig, SimpleMeterRegistry()).use { db ->
            db.transaction {
                val repositories = registre.provider(it)
                val behandlinger = repositories.provide<BehandlingRepository>()
                val behandlingId = behandlinger.opprettBehandling(journalpost.journalpostId(), TypeBehandling.Under18)
                val lagretPerson = repositories.provide<PersonRepository>().finnEllerOpprett(person.identer.toList())
                repositories.provide<Under18Repository>().lagreSøknadsgrunnlag(
                    behandlingId, Under18Søknadsgrunnlag(lagretPerson.id, setOf(journalpost.journalpostId()))
                )
                behandlinger.hent(behandlingId)
            }
        }
    }

    private fun hentForeldreansvar(referanse: UUID, navIdent: String): List<ForeldreansvarDto> {
        val svar = HttpClient.newHttpClient().send(
            foreldreansvarForespørsel(referanse, navIdent),
            HttpResponse.BodyHandlers.ofInputStream()
        )
        return svar.body().use { innhold ->
            assertThat(svar.statusCode()).describedAs("HTTP-status for foreldreansvar").isEqualTo(200)
            // Ingen personopplysninger skal kunne skjules i felter utenfor DTO-en.
            DefaultJsonMapper.objectMapper().readerForListOf(ForeldreansvarDto::class.java)
                .with(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .readValue(innhold)
        }
    }

    private fun foreldreansvarForespørsel(referanse: UUID, navIdent: String): HttpRequest =
        HttpRequest.newBuilder(URI("http://localhost:$port/api/behandling/$referanse/grunnlag/under18/foreldreansvar"))
            .header("Authorization", "Bearer ${FakeServers.saksbehandlerToken(navIdent)}").GET().build()

    @Test
    fun `Under18-grunnlaget sorterer søknader etter mottakstid og ikke journalpost-ID`() {
        val nyereSøknad = TestJournalposter.papirsøknad().tilJournalpost()
        val eldreSøknad = TestJournalposter.leggTil {
            papirsøknad()
            journalpostId = nyereSøknad.journalpostId.referanse + 1
            fnr = nyereSøknad.person.aktivIdent().identifikator
        }.tilJournalpost(mottattDato = nyereSøknad.mottattDato.minusDays(1))
        val under18 = lagreUnder18Behandling(nyereSøknad, eldreSøknad)

        val grunnlag = hentUnder18Grunnlag(under18)

        assertThat(grunnlag.søknader.map { it.journalpostId })
            .containsExactly(eldreSøknad.journalpostId, nyereSøknad.journalpostId)
    }

    @Test
    fun `Under18-grunnlaget viser dokumentbehandlingen for den tilknyttede journalposten`() {
        val (under18, dokumentbehandling) = opprettUnder18MedDokumentbehandling()

        val grunnlag = hentUnder18Grunnlag(under18)

        val søknad = grunnlag.søknader.single()
        assertThat(søknad.tilknyttetJournalpostId).isEqualTo(dokumentbehandling.journalpostId)
        assertThat(søknad.dokumentbehandling?.referanse).isEqualTo(dokumentbehandling.referanse.referanse)
        assertThat(grunnlag.samtykkevurdering?.beggeForeldreSamtykket).isEqualTo(true)
    }

    @Test
    fun `Under18-grunnlaget avvises hvis en av journalpostene mangler lesetilgang`() {
        val (under18, dokumentbehandling) = opprettUnder18MedDokumentbehandling()
        val journalposter = listOf(under18.journalpostId, dokumentbehandling.journalpostId)
        val klient = HttpClient.newHttpClient()

        val svarPerJournalpost = journalposter.associateWith { journalpostId ->
            FakeServers.journalposterUtenLesetilgang.add(journalpostId.referanse)
            try {
                klient.send(
                    under18Forespørsel(under18, "Begrenset${journalpostId.referanse}"),
                    HttpResponse.BodyHandlers.ofByteArray()
                )
            } finally {
                FakeServers.journalposterUtenLesetilgang.remove(journalpostId.referanse)
            }
        }

        svarPerJournalpost.forEach { (journalpostId, svar) ->
            assertThat(svar.statusCode())
                .describedAs("HTTP-status uten lesetilgang til journalpost %s", journalpostId)
                .isEqualTo(403)
            assertThat(svar.body().decodeToString()).doesNotContain(
                journalpostId.referanse.toString(),
                dokumentbehandling.referanse.referanse.toString(),
            )
        }
    }

    private fun lagreUnder18Behandling(
        hovedsøknad: Journalpost,
        vararg andreSøknader: Journalpost,
        saksnummer: String? = null,
    ): Behandling = initDatasource(dbConfig, SimpleMeterRegistry()).use { db ->
        db.transaction {
            val provider = registre.provider(it)
            val person = provider.provide<PersonRepository>().finnEllerOpprett(hovedsøknad.person.identer())
            val søknader = listOf(hovedsøknad) + andreSøknader
            val journalposter = provider.provide<JournalpostRepository>()
            søknader.forEach { journalpost -> journalposter.lagre(journalpost.copy(person = person)) }
            val behandlinger = provider.provide<BehandlingRepository>()
            val id = behandlinger.opprettBehandling(hovedsøknad.journalpostId, TypeBehandling.Under18)
            val repository = provider.provide<Under18Repository>()
            repository.lagreSøknadsgrunnlag(
                id,
                Under18Søknadsgrunnlag(person.id, søknader.map { journalpost -> journalpost.journalpostId }.toSet())
            )
            if (saksnummer != null) {
                repository.lagreSamtykkevurdering(id, Under18SamtykkeVurdering(true))
                provider.provide<SaksnummerRepository>().lagreSakVurdering(id, Saksvurdering(saksnummer))
            }
            behandlinger.hent(id)
        }
    }

    private fun opprettUnder18MedDokumentbehandling(): Pair<Behandling, Behandling> {
        val søknad = TestJournalposter.papirsøknad().tilJournalpost()
        val saksnummer = "L1-test"
        val under18 = lagreUnder18Behandling(søknad, saksnummer = saksnummer)
        val tilknyttetJournalpost = gateways.provide<DokarkivGateway>().knyttTilAnnenSak(søknad, saksnummer, "9999")
        val dokumentbehandling = initDatasource(dbConfig, SimpleMeterRegistry()).use { db ->
            db.transaction {
                val behandlinger = registre.provider(it).provide<BehandlingRepository>()
                behandlinger.hent(
                    behandlinger.opprettBehandling(tilknyttetJournalpost, TypeBehandling.DokumentHåndtering)
                )
            }
        }
        return under18 to dokumentbehandling
    }

    private fun hentUnder18Grunnlag(behandling: Behandling): Under18Grunnlag {
        val svar = HttpClient.newHttpClient().send(
            under18Forespørsel(behandling, "Leser"),
            HttpResponse.BodyHandlers.ofInputStream()
        )
        return svar.body().use { innhold ->
            assertThat(svar.statusCode()).describedAs("HTTP-status for Under18-grunnlag").isEqualTo(200)
            DefaultJsonMapper.fromJson<Under18Grunnlag>(innhold)
        }
    }

    private fun under18Forespørsel(behandling: Behandling, navIdent: String): HttpRequest =
        HttpRequest.newBuilder(
            URI("http://localhost:$port/api/behandling/${behandling.referanse.referanse}/grunnlag/under18")
        ).header("Authorization", "Bearer ${FakeServers.saksbehandlerToken(navIdent)}").GET().build()

    @Test
    fun `fullført journalføring viser tilknyttet Under18-behandling som neste behandling`() {
        val søknad = TestJournalposter.papirsøknad().tilJournalpost()
        val (journalføring, under18) = initDatasource(dbConfig, SimpleMeterRegistry()).use { db ->
            db.transaction {
                val provider = registre.provider(it)
                val person = provider.provide<PersonRepository>().finnEllerOpprett(søknad.person.identer())
                provider.provide<JournalpostRepository>().lagre(søknad.copy(person = person))

                val behandlinger = provider.provide<BehandlingRepository>()
                val journalføringId = behandlinger.opprettBehandling(søknad.journalpostId, TypeBehandling.Journalføring)
                val under18Id = behandlinger.opprettBehandling(søknad.journalpostId, TypeBehandling.Under18)
                provider.provide<Under18Repository>().lagreSøknadsgrunnlag(
                    under18Id,
                    Under18Søknadsgrunnlag(person.id, setOf(søknad.journalpostId))
                )
                behandlinger.leggTilNyttAktivtSteg(
                    journalføringId,
                    StegTilstand(stegType = StegType.IVERKSETTES, stegStatus = StegStatus.AVSLUTTER)
                )
                behandlinger.oppdaterBehandlingStatus(journalføringId, Status.AVSLUTTET)
                behandlinger.hent(journalføringId) to behandlinger.hent(under18Id)
            }
        }

        val uri = URI("http://localhost:$port/api/behandling/${journalføring.referanse.referanse}/flyt")
        val request = HttpRequest.newBuilder(uri)
            .header("Authorization", "Bearer ${FakeServers.saksbehandlerToken("Under18FlytLeser")}").GET().build()
        val svar = HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString())

        assertThat(svar.statusCode()).describedAs("HTTP-svar: %s", svar.body()).isEqualTo(200)
        val flyt = DefaultJsonMapper.fromJson<BehandlingFlytOgTilstandDto>(svar.body())
        assertThat(flyt.aktivGruppe).isEqualTo(StegGruppe.IVERKSETTES)
        assertThat(flyt.nesteBehandlingId).isEqualTo(under18.referanse.referanse)
    }

    @Test
    fun `journalpostlisten krever behandlingstilgang og viser bare journalposter med lesetilgang`() {
        val kilde = TestJournalposter.leggTil {}
        val annen = TestJournalposter.leggTil { fnr = kilde.brukerId }
        initDatasource(dbConfig, SimpleMeterRegistry()).use { db ->
            val behandling = db.transaction {
                val repositories = registre.provider(it)
                val journalpost = kilde.tilJournalpost()
                val person = repositories.provide<PersonRepository>().finnEllerOpprett(journalpost.person.identer())
                repositories.provide<JournalpostRepository>().lagre(journalpost.copy(person = person))
                val behandlinger = repositories.provide<BehandlingRepository>()
                behandlinger.hent(behandlinger.opprettBehandling(kilde.journalpostId(), TypeBehandling.Journalføring))
            }
            val uri = "http://localhost:$port/api/behandling/${behandling.referanse.referanse}/journalposter"
            val http = HttpClient.newHttpClient()
            fun forespørsel(ident: String): HttpRequest =
                HttpRequest.newBuilder(URI(uri))
                    .header("Authorization", "Bearer ${FakeServers.saksbehandlerToken(ident)}").GET().build()

            FakeServers.journalposterUtenLesetilgang.add(annen.journalpostId)
            try {
                val begrenset = http.send(
                    forespørsel("BegrensetOversikt${annen.journalpostId}"),
                    HttpResponse.BodyHandlers.ofInputStream()
                )
                val oversikt = begrenset.body().use { innhold ->
                    assertThat(begrenset.statusCode()).isEqualTo(200)
                    DefaultJsonMapper.fromJson<JournalposterRespons>(innhold)
                }
                assertThat(oversikt.journalposter.map { it.journalpostId }).containsExactly(kilde.journalpostId.toString())

                FakeServers.journalposterUtenLesetilgang.add(kilde.journalpostId)
                val avvist = http.send(
                    forespørsel("IngenBehandlingstilgang${kilde.journalpostId}"),
                    HttpResponse.BodyHandlers.discarding()
                )
                assertThat(avvist.statusCode()).isEqualTo(403)
            } finally {
                FakeServers.journalposterUtenLesetilgang.remove(annen.journalpostId)
                FakeServers.journalposterUtenLesetilgang.remove(kilde.journalpostId)
            }
        }
    }

}
