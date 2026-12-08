package no.nav.aap.postmottak

import com.fasterxml.jackson.databind.ObjectMapper
import io.ktor.server.engine.ConnectorType
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import kotlinx.coroutines.runBlocking
import no.nav.aap.komponenter.config.requiredConfigForKey
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.httpklient.httpclient.ClientConfig
import no.nav.aap.komponenter.httpklient.httpclient.RestClient
import no.nav.aap.komponenter.httpklient.httpclient.error.DefaultResponseHandler
import no.nav.aap.komponenter.httpklient.httpclient.post
import no.nav.aap.komponenter.httpklient.httpclient.request.GetRequest
import no.nav.aap.komponenter.httpklient.httpclient.request.PostRequest
import no.nav.aap.komponenter.httpklient.httpclient.tokenprovider.NoTokenTokenProvider
import no.nav.aap.komponenter.httpklient.httpclient.tokenprovider.OidcToken
import no.nav.aap.komponenter.httpklient.httpclient.tokenprovider.azurecc.AzureOBOTokenProvider
import no.nav.aap.postmottak.faktagrunnlag.register.PersonRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.gateway.DokarkivGateway
import no.nav.aap.postmottak.gateway.Bostedsadresse
import no.nav.aap.postmottak.gateway.ForelderUtenIdentifikator
import no.nav.aap.postmottak.gateway.Foreldreansvar
import no.nav.aap.postmottak.gateway.Matrikkeladresse
import no.nav.aap.postmottak.gateway.Navn
import no.nav.aap.postmottak.gateway.UkjentBosted
import no.nav.aap.postmottak.gateway.UtenlandskAdresse
import no.nav.aap.postmottak.gateway.Vegadresse
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandling
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingRepository
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.DokumentInfoId
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.repository.postgresRepositoryRegistry
import no.nav.aap.postmottak.test.FakeServers
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.fakes.vedlegg
import no.nav.aap.postmottak.test.modell.TestPerson
import no.nav.aap.postmottak.test.modell.TestPersoner
import no.nav.aap.postmottak.under18.Under18Repository
import no.nav.aap.postmottak.under18.Under18SamtykkeVurdering
import no.nav.aap.postmottak.under18.Under18Søknadsgrunnlag
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Tag
import java.io.BufferedWriter
import java.io.FileWriter
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.fail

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

        private val client: RestClient<InputStream> = RestClient(
            config = ClientConfig(scope = "postmottak-backend"),
            tokenProvider = AzureOBOTokenProvider,
            responseHandler = DefaultResponseHandler()
        )

        private var token: OidcToken? = null
        private fun getToken(): OidcToken {
            val client = RestClient(
                config = ClientConfig(scope = "postmottak-backend"),
                tokenProvider = NoTokenTokenProvider(),
                responseHandler = DefaultResponseHandler()
            )
            return token ?: OidcToken(
                client.post<Unit, FakeServers.TestToken>(
                    URI.create(requiredConfigForKey("NAIS_TOKEN_ENDPOINT")),
                    PostRequest(Unit)
                )!!.access_token
            )
        }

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
        val forelder = TestPersoner.leggTil(TestPerson(
            navn = Navn("Kari", null, "Normann"),
            bostedsadresser = listOf(
                Bostedsadresse(
                    coAdressenavn = "c/o Normann",
                    vegadresse = Vegadresse("4", "B", "Testveien", "Huset", "0001"),
                ),
                Bostedsadresse(matrikkeladresse = Matrikkeladresse("Gården", "0002", "0301")),
                Bostedsadresse(utenlandskAdresse = UtenlandskAdresse(
                    "Testgatan 2", "Etasje 3", "Postboks 4", "12345", "Stockholm", "Stockholm", "SWE"
                )),
                Bostedsadresse(ukjentBosted = UkjentBosted("0301")),
                Bostedsadresse(),
            ),
        ))
        val barn = TestPersoner.leggTil(TestPerson(foreldreansvar = listOf(
            Foreldreansvar("mor", forelder.aktivIdent().identifikator, null, null)
        )))
        val behandling = opprettUnder18ForPerson(barn)

        val førsteSvar = hentForeldreansvar(behandling.referanse.referanse, "ForeldreansvarLeser")
        assertEquals(200, førsteSvar.statusCode(), førsteSvar.body())
        val første = ObjectMapper().readTree(førsteSvar.body()).single()
        assertEquals("mor", første.required("ansvar").asText())
        assertEquals("Kari", første.required("navn").required("fornavn").asText())
        val adresser = første.required("bostedsadresser")
        assertEquals(5, adresser.size())
        mapOf(
            "/0/coAdressenavn" to "c/o Normann",
            "/0/vegadresse/husnummer" to "4",
            "/0/vegadresse/husbokstav" to "B",
            "/0/vegadresse/adressenavn" to "Testveien",
            "/0/vegadresse/tilleggsnavn" to "Huset",
            "/0/vegadresse/postnummer" to "0001",
            "/1/matrikkeladresse/tilleggsnavn" to "Gården",
            "/1/matrikkeladresse/postnummer" to "0002",
            "/1/matrikkeladresse/kommunenummer" to "0301",
            "/2/utenlandskAdresse/adressenavnNummer" to "Testgatan 2",
            "/2/utenlandskAdresse/bygningEtasjeLeilighet" to "Etasje 3",
            "/2/utenlandskAdresse/postboksNummerNavn" to "Postboks 4",
            "/2/utenlandskAdresse/postkode" to "12345",
            "/2/utenlandskAdresse/bySted" to "Stockholm",
            "/2/utenlandskAdresse/regionDistriktOmråde" to "Stockholm",
            "/2/utenlandskAdresse/landkode" to "SWE",
            "/3/ukjentBosted/bostedskommune" to "0301",
        ).forEach { (sti, forventet) ->
            assertEquals(forventet, adresser.at(sti).asText(), sti)
        }
        listOf("coAdressenavn", "vegadresse", "matrikkeladresse", "utenlandskAdresse", "ukjentBosted")
            .forEach { assertFalse(adresser[4].hasNonNull(it), it) }

        TestPersoner.leggTil(barn.copy(foreldreansvar = listOf(
            Foreldreansvar("felles", forelder.aktivIdent().identifikator, null, null),
            Foreldreansvar("felles", null, null, ForelderUtenIdentifikator(Navn("Per", null, "Normann"))),
            Foreldreansvar("mor", null, forelder.aktivIdent().identifikator, null),
        )))
        val andreSvar = hentForeldreansvar(behandling.referanse.referanse, "ForeldreansvarLeser")
        assertEquals(200, andreSvar.statusCode(), andreSvar.body())
        val andre = ObjectMapper().readTree(andreSvar.body()).toList()
        assertEquals(2, andre.size)
        assertEquals(listOf("felles", "felles"), andre.map { it.required("ansvar").asText() })
        assertEquals("Per", andre.last().required("navn").required("fornavn").asText())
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
        val barn = TestPersoner.leggTil(TestPerson(foreldreansvar = listOf(
            Foreldreansvar("far", forelderIdent, null, null)
        )))
        val behandling = opprettUnder18ForPerson(barn)
        FakeServers.personerUtenLesetilgang.add(forelderIdent)
        try {
            val svar = hentForeldreansvar(behandling.referanse.referanse, "BegrensetForeldreansvar$forelderIdent")
            assertEquals(200, svar.statusCode(), svar.body())
            val foreldreansvar = ObjectMapper().readTree(svar.body()).single()
            assertFalse(foreldreansvar.required("harLesetilgang").asBoolean())
            assertFalse(foreldreansvar.hasNonNull("navn"))
            assertEquals(0, foreldreansvar.required("bostedsadresser").size())
            assertFalse(svar.body().contains(forelderIdent))
        } finally {
            FakeServers.personerUtenLesetilgang.remove(forelderIdent)
        }
        FakeServers.journalposterUtenLesetilgang.add(behandling.journalpostId.referanse)
        try {
            val svar = hentForeldreansvar(behandling.referanse.referanse, "IngenForeldreansvarTilgang")
            assertEquals(403, svar.statusCode(), svar.body())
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

    private fun hentForeldreansvar(referanse: UUID, navIdent: String): HttpResponse<String> =
        HttpClient.newHttpClient().send(
            HttpRequest.newBuilder(URI("http://localhost:$port/api/behandling/$referanse/grunnlag/under18/foreldreansvar"))
                .header("Authorization", "Bearer ${FakeServers.saksbehandlerToken(navIdent)}").GET().build(),
            HttpResponse.BodyHandlers.ofString()
        )

    @Test
    fun `Under18 viser dokumentbehandlingen uten å endre versjon og avviser hele svaret ved manglende tilgang`() {
        val kilde = TestJournalposter.leggTil {
            dokumenter = listOf(vedlegg("Søknad").copy(dokumentInfoId = DokumentInfoId("482171")))
        }.tilJournalpost()
        val sak = "L1-test"
        initDatasource(dbConfig, SimpleMeterRegistry()).use { db ->
            val under18 = db.transaction {
                val provider = registre.provider(it)
                val behandlinger = provider.provide<BehandlingRepository>()
                val id = behandlinger.opprettBehandling(kilde.journalpostId, TypeBehandling.Under18)
                val person = provider.provide<PersonRepository>().finnEllerOpprett(kilde.person.identer())
                val repository = provider.provide<Under18Repository>()
                repository.lagreSøknadsgrunnlag(id, Under18Søknadsgrunnlag(person.id, setOf(kilde.journalpostId)))
                repository.lagreSamtykkevurdering(id, Under18SamtykkeVurdering(true))
                provider.provide<SaksnummerRepository>().lagreSakVurdering(id, Saksvurdering(sak))
                behandlinger.hent(id)
            }
            val uri = URI("http://localhost:$port/api/behandling/${under18.referanse.referanse}/grunnlag/under18")
            val http = HttpClient.newHttpClient()
            fun hent(ident: String): HttpResponse<String> {
                val request = HttpRequest.newBuilder(uri)
                    .header("Authorization", "Bearer ${FakeServers.saksbehandlerToken(ident)}").GET().build()
                return http.send(request, HttpResponse.BodyHandlers.ofString())
            }
            val utenKobling = hent("Leser")
            assertEquals(200, utenKobling.statusCode(), utenKobling.body())
            assertFalse(ObjectMapper().readTree(utenKobling.body()).required("søknader")
                .single().hasNonNull("tilknyttetJournalpostId"))

            val ny = gateways.provide<DokarkivGateway>().knyttTilAnnenSak(kilde, sak, "9999")
            val dokument = db.transaction {
                val behandlinger = registre.provider(it).provide<BehandlingRepository>()
                behandlinger.hent(behandlinger.opprettBehandling(ny, TypeBehandling.DokumentHåndtering))
            }
            repeat(2) {
                val svar = hent("Leser")
                assertEquals(200, svar.statusCode(), svar.body())
                val json = ObjectMapper().readTree(svar.body())
                assertEquals(under18.versjon, json.required("behandling").required("versjon").longValue())
                val søknad = json.required("søknader").single()
                assertEquals(ny.referanse, søknad.required("tilknyttetJournalpostId").longValue())
                assertEquals(dokument.referanse.referanse.toString(),
                    søknad.required("dokumentbehandling").required("referanse").textValue())
                assertEquals(true, json.required("samtykkevurdering").required("beggeForeldreSamtykket").booleanValue())
                assertFalse(json.required("samtykkevurdering").has("samtykkeJournalpostIder"))
            }
            for (skjermet in listOf(kilde.journalpostId, ny)) {
                FakeServers.journalposterUtenLesetilgang.add(skjermet.referanse)
                try {
                    val svar = hent("Begrenset${skjermet.referanse}")
                    assertEquals(403, svar.statusCode())
                    assertFalse(svar.body().contains(skjermet.referanse.toString()))
                    assertFalse(svar.body().contains(dokument.referanse.referanse.toString()))
                } finally {
                    FakeServers.journalposterUtenLesetilgang.remove(skjermet.referanse)
                }
            }
        }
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
            fun hent(ident: String): HttpResponse<String> =
                http.send(
                    HttpRequest.newBuilder(URI(uri))
                        .header("Authorization", "Bearer ${FakeServers.saksbehandlerToken(ident)}").GET().build(),
                    HttpResponse.BodyHandlers.ofString()
                )

            FakeServers.journalposterUtenLesetilgang.add(annen.journalpostId)
            try {
                val begrenset = hent("BegrensetOversikt${annen.journalpostId}")
                assertEquals(200, begrenset.statusCode(), begrenset.body())
                val synlig = ObjectMapper().readTree(begrenset.body()).required("journalposter").single()
                assertEquals(kilde.journalpostId.toString(), synlig.required("journalpostId").asText())

                FakeServers.journalposterUtenLesetilgang.add(kilde.journalpostId)
                val avvist = hent("IngenBehandlingstilgang${kilde.journalpostId}")
                assertEquals(403, avvist.statusCode(), avvist.body())
            } finally {
                FakeServers.journalposterUtenLesetilgang.remove(annen.journalpostId)
                FakeServers.journalposterUtenLesetilgang.remove(kilde.journalpostId)
            }
        }
    }

    @Test
    fun `skal lagre openapi som fil`() {
        val openApiDoc =
            requireNotNull(
                client.get(
                    URI.create("http://localhost:$port/openapi.json"),
                    GetRequest(currentToken = getToken())
                ) { body, _ ->
                    String(body.readAllBytes(), StandardCharsets.UTF_8)
                }
            )

        try {
            val writer = BufferedWriter(FileWriter("../openapi.json"))
            writer.write(openApiDoc)

            writer.close()
        } catch (_: Exception) {
            fail()
        }

    }

}