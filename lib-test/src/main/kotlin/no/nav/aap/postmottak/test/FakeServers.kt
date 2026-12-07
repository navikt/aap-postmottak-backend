package no.nav.aap.postmottak.test

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import com.nimbusds.jwt.JWTParser
import io.ktor.http.*
import io.ktor.serialization.jackson.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.coroutines.runBlocking
import no.nav.aap.fordeler.arena.ArenaOpprettOppgaveForespørsel
import no.nav.aap.fordeler.arena.ArenaOpprettOppgaveRespons
import no.nav.aap.komponenter.json.DefaultJsonMapper
import no.nav.aap.postmottak.gateway.JournalpostSak
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.gateway.Navn
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.klient.arena.BehandleKjoerelisteOgOpprettOppgaveRequest
import no.nav.aap.postmottak.klient.arena.BehandleKjoerelisteOgOpprettOppgaveResponse
import no.nav.aap.postmottak.klient.arena.HentNyesteAktivSakRequest
import no.nav.aap.postmottak.klient.dokarkiv.EndreTemaRequest
import no.nav.aap.postmottak.klient.dokarkiv.FerdigstillRequest
import no.nav.aap.postmottak.klient.dokarkiv.KnyttTilAnnenSakRequest
import no.nav.aap.postmottak.klient.dokarkiv.KnyttTilAnnenSakResponse
import no.nav.aap.postmottak.klient.dokarkiv.OppdaterJournalpostRequest
import no.nav.aap.postmottak.klient.dokarkiv.OpprettJournalpostRequest
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.fakes.arenaoppslagFake
import no.nav.aap.postmottak.test.fakes.behandlingsflytFake
import no.nav.aap.postmottak.test.fakes.gosysOppgaveFake
import no.nav.aap.postmottak.test.fakes.nomFake
import no.nav.aap.postmottak.test.fakes.norgFake
import no.nav.aap.postmottak.test.fakes.safFake
import no.nav.aap.postmottak.test.fakes.unleashFake
import no.nav.aap.postmottak.test.fakes.veilarbarena
import no.nav.aap.postmottak.test.modell.TestPersoner
import no.nav.aap.tilgang.JournalpostTilgangRequest
import no.nav.aap.tilgang.PersonTilgangRequest
import no.nav.aap.tilgang.TilgangResponse
import org.slf4j.Logger
import org.slf4j.LoggerFactory
import java.time.LocalDate
import java.util.*
import java.util.concurrent.atomic.AtomicBoolean

class FakeServers : AutoCloseable {
    companion object {
        val journalposterUtenLesetilgang = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()
        val personerUtenLesetilgang = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

        fun saksbehandlerToken(navIdent: String): String =
            AzureTokenGen("postmottak", "postmottak").generate(isApp = false, navIdent = navIdent)
    }
    private val log: Logger = LoggerFactory.getLogger(javaClass)

    private val texas = embeddedServer(Netty, port = 0) { texasFakes() }
    private val oppgave = embeddedServer(Netty, port = 0, module = { oppgaveFake() })

    val saf = embeddedServer(Netty, port = 0, module = { safFake() })
    val joark = embeddedServer(Netty, port = 0, module = { joarkFake() })
    val behandlingsflyt = embeddedServer(Netty, port = 0, module = { behandlingsflytFake() })
    val tilgang = embeddedServer(Netty, port = 0, module = { tilgangFake() })
    val gosysOppgave = embeddedServer(Netty, port = 0, module = { gosysOppgaveFake() })
    val arenaoppslag = embeddedServer(Netty, port = 0, module = { arenaoppslagFake() })
    val pdl = embeddedServer(Netty, port = 0, module = { pdlFake() })
    val fssProxy = embeddedServer(Netty, port = 0, module = { fssProxy() })
    val nomFake = embeddedServer(Netty, port = 0, module = { nomFake() })
    val norgFake = embeddedServer(Netty, port = 0, module = { norgFake() })
    val staistikkFake = embeddedServer(Netty, port = 0, module = { statistikkFake() })
    val veilarbarena = embeddedServer(Netty, port = 0, module = { veilarbarena() })
    val eregFake = embeddedServer(Netty, port = 0, module = { eregFake() })
    val unleash = embeddedServer(Netty, port = 0, module = { unleashFake() })

    private val started = AtomicBoolean(false)

    private fun setProperties() {
        Thread.currentThread().setUncaughtExceptionHandler { _, e -> log.error("Uhåndtert feil", e) }

        System.setProperty("NAIS_CLUSTER_NAME", "LOCAL")
        System.setProperty("NAIS_APP_NAME", "postmottak-backend")
        System.setProperty("NAIS_TEAM_AAP", "nais-team-aap")

        // Texas
        System.setProperty("NAIS_TOKEN_ENDPOINT", "http://localhost:${texas.port()}/token")
        System.setProperty("NAIS_TOKEN_EXCHANGE_ENDPOINT", "http://localhost:${texas.port()}/token/exchange")
        System.setProperty("NAIS_TOKEN_INTROSPECTION_ENDPOINT", "http://localhost:${texas.port()}/introspect")

        // Gosys
        System.setProperty("GOSYS_URL", "http://localhost:1234/")

        // Unleash
        System.setProperty("UNLEASH_SERVER_API_URL", "http://localhost:${unleash.port()}")
        System.setProperty("UNLEASH_SERVER_API_TOKEN", "dummy")

        // Oppgave
        System.setProperty("INTEGRASJON_OPPGAVE_SCOPE", "oppgave")
        if (System.getenv("INTEGRASJON_OPPGAVE_URL").isNullOrEmpty()) {
            System.setProperty("INTEGRASJON_OPPGAVE_URL", "http://localhost:${oppgave.port()}")
        }

        // Gosys-oppgave
        System.setProperty("INTEGRASJON_OPPGAVEAPI_SCOPE", "gosysOppgave")
        System.setProperty("INTEGRASJON_OPPGAVEAPI_URL", "http://localhost:${gosysOppgave.port()}")

        // Behandlingsflyt
        System.setProperty("INTEGRASJON_BEHANDLINGSFLYT_SCOPE", "behandlingsflyt")
        if (System.getenv("INTEGRASJON_BEHANDLINGSFLYT_URL").isNullOrEmpty()) {
            System.setProperty("INTEGRASJON_BEHANDLINGSFLYT_URL", "http://localhost:${behandlingsflyt.port()}")
        }

        // Saf
        System.setProperty("INTEGRASJON_SAF_URL_GRAPHQL", "http://localhost:${saf.port()}/graphql")
        System.setProperty("INTEGRASJON_SAF_SCOPE", "saf")
        System.setProperty("INTEGRASJON_SAF_URL_REST", "http://localhost:${saf.port()}/rest")

        // Joark
        System.setProperty("INTEGRASJON_JOARK_URL", "http://localhost:${joark.port()}")
        System.setProperty("INTEGRASJON_JOARK_SCOPE", "scope")

        // Tilgang
        System.setProperty("INTEGRASJON_TILGANG_URL", "http://localhost:${tilgang.port()}")
        System.setProperty("INTEGRASJON_TILGANG_SCOPE", "scope")

        // Aap Arenaoppslag
        System.setProperty("INTEGRASJON_AAP_ARENAOPPSLAG_PROXY_URL", "http://localhost:${arenaoppslag.port()}")
        System.setProperty("INTEGRASJON_AAP_ARENAOPPSLAG_SCOPE", "scope")

        // PDL
        System.setProperty("INTEGRASJON_PDL_URL", "http://localhost:${pdl.port()}")
        System.setProperty("INTEGRASJON_PDL_SCOPE", "scope")

        // Aap FSS proxy
        System.setProperty("INTEGRASJON_AAP_FSS_PROXY_URL", "http://localhost:${fssProxy.port()}")
        System.setProperty("INTEGRASJON_AAP_FSS_PROXY_SCOPE", "scope")

        // NOM
        System.setProperty("INTEGRASJON_NOM_URL", "http://localhost:${nomFake.port()}")
        System.setProperty("INTEGRASJON_NOM_SCOPE", "scope")

        // NORG
        System.setProperty("INTEGRASJON_NORG_URL", "http://localhost:${norgFake.port()}")

        // Statistikk
        System.setProperty("INTEGRASJON_STATISTIKK_URL", "http://localhost:${staistikkFake.port()}")
        System.setProperty("INTEGRASJON_STATISTIKK_SCOPE", "scope")

        // Veilarbarena
        System.setProperty("INTEGRASJON_VEILARBARENA_URL", "http://localhost:${veilarbarena.port()}")
        System.setProperty("INTEGRASJON_VEILARBARENA_SCOPE", "scope")

        // Ereg
        System.setProperty("INTEGRASJON_EREG_URL", "http://localhost:${eregFake.port()}")
        System.setProperty("INTEGRASJON_EREG_SCOPE", "scope")

        System.setProperty("AAP_DRIFT", UUID.randomUUID().toString())
        System.setProperty("AAP_DRIFT_LES", UUID.randomUUID().toString())
    }

    fun start() {
        log.info("STARTER")
        if (started.get()) {
            return
        }

        listOf(
            texas,
            unleash,
            oppgave,
            saf,
            joark,
            behandlingsflyt,
            tilgang,
            gosysOppgave,
            arenaoppslag,
            pdl,
            fssProxy,
            nomFake,
            norgFake,
            staistikkFake,
            veilarbarena,
            eregFake,
        ).parallelStream().forEach { it.start() }

        setProperties()

        started.set(true)
    }

    override fun close() {
        log.info("Closing Servers.")
        if (!started.get()) {
            return
        }
        texas.stop()
        unleash.stop()
        oppgave.stop()
        saf.stop()
        joark.stop()
        nomFake.stop()
        behandlingsflyt.stop()
        tilgang.stop()
        gosysOppgave.stop()
        arenaoppslag.stop()
        pdl.stop()
        fssProxy.stop()
        norgFake.stop()
        staistikkFake.stop()
        veilarbarena.stop()
        eregFake.stop()
    }

    private fun Application.oppgaveFake() {
        install(ContentNegotiation) {
            jackson {
                registerModule(JavaTimeModule())
            }
        }
        install(StatusPages) {
            exception<Throwable> { call, cause ->
                this@oppgaveFake.log.info(
                    "Inntekt :: Ukjent feil ved kall til '{}'",
                    call.request.local.uri,
                    cause
                )
                call.respond(status = HttpStatusCode.InternalServerError, message = ErrorRespons(cause.message))
            }
        }
        routing {
            post("/behandling") {
                call.respond(HttpStatusCode.NoContent)
            }
        }
        routing {
            post("/oppdater-postmottak-oppgaver") {
                call.respond(HttpStatusCode.NoContent)
            }
        }
    }

    private fun Application.statistikkFake() {
        install(ContentNegotiation) {
            jackson {
                registerModule(JavaTimeModule())
            }
        }
        install(StatusPages) {
            exception<Throwable> { call, cause ->
                call.respond(status = HttpStatusCode.InternalServerError, message = ErrorRespons(cause.message))
            }
        }
        routing {
            post("/postmottak") {
                call.respond(HttpStatusCode.OK, "{}")
            }
        }
    }

    private fun Application.joarkFake() {
        install(ContentNegotiation) {
            jackson()
        }
        routing {
            post("/rest/journalpostapi/v1/journalpost") {
                call.receive<OpprettJournalpostRequest>()
                call.respondText { """{"journalpostId": "467011765"}""" }
            }
            put("/rest/journalpostapi/v1/journalpost/{journalpostId}/knyttTilAnnenSak") {
                val kilde = TestJournalposter.hentJournalpost(requireNotNull(call.parameters["journalpostId"]).toLong())
                    ?: return@put call.respond(HttpStatusCode.NotFound)
                val request = call.receive<KnyttTilAnnenSakRequest>()
                val dokumenter = kilde.tilJournalpost().dokumenter.filter {
                    it.dokumentInfoId.dokumentInfoId.toLong() in request.dokumenter
                }
                require(dokumenter.size == request.dokumenter.size) { "Dokumentene finnes ikke på kildejournalposten" }
                val nyJournalpost = TestJournalposter.leggTil {
                    fnr = request.bruker.id
                    tema = request.tema
                    kanal = kilde.kanal
                    brevkode = kilde.brevkode
                    status = Journalstatus.JOURNALFOERT
                    fagsak = JournalpostSak(request.sakstype, request.fagsakId, request.fagsaksystem)
                    this.dokumenter = dokumenter
                    journalførendeEnhet = request.journalfoerendeEnhet
                    avsenderMottaker = kilde.avsenderMottaker
                    digitalSøknad = kilde.digitalSøknad
                    mottattTid = kilde.mottattTid
                }
                call.respond(KnyttTilAnnenSakResponse(nyJournalpost.journalpostId))
            }
            put("/rest/journalpostapi/v1/journalpost/{journalpostId}") {
                val request = call.receive<JsonNode>()
                if (request.has("sak")) {
                    val endring = DefaultJsonMapper.fromJson<OppdaterJournalpostRequest>(request.toString())
                    val id = requireNotNull(call.parameters["journalpostId"]).toLong()
                    TestJournalposter.hentJournalpost(id)?.let {
                        TestJournalposter.oppdater(it.copy(fagsak = endring.sak, tema = endring.tema))
                    }
                } else {
                    require(request.fieldNames().asSequence().toSet() == setOf("tema"))
                    DefaultJsonMapper.fromJson<EndreTemaRequest>(request.toString())
                }
                call.respondText { """{"journalpostId": "467011764"}""" }
            }
            patch("/rest/journalpostapi/v1/journalpost/{journalpostId}/ferdigstill") {
                call.receive<FerdigstillRequest>()
                val id = requireNotNull(call.parameters["journalpostId"]).toLong()
                TestJournalposter.hentJournalpost(id)?.let {
                    TestJournalposter.oppdater(it.copy(status = Journalstatus.JOURNALFOERT))
                }
                call.respondText(ContentType.Text.Plain) {
                    "I'm just a string"
                }
            }
        }
    }

    private fun Application.pdlFake() {
        install(ContentNegotiation) {
            jackson {
                registerModule(JavaTimeModule())
                disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            }
        }

        routing {
            post("/graphql") {
                val body = call.receive<String>()
                if (body.contains("hentIdenter")) {
                    call.respondText(genererHentIdenterRespons(body))
                } else if (body.contains("hentPersonBolk")) {
                    call.respondText(genererHentPersonBolkRespons(body))
                } else if (body.contains("hentGeografiskTilknytning")) {
                    call.respondText(genererHentAdressebeskytelseOgGeotilknytning())
                } else {
                    call.respondText(genererHentPersonRespons(body))
                }
            }
        }
    }

    private fun Application.texasFakes() {
        install(ContentNegotiation) {
            jackson()
        }
        install(StatusPages) {
            exception<Throwable> { call, cause ->
                this@texasFakes.log.info("TEXAS :: Ukjent feil ved kall til '{}'", call.request.local.uri, cause)
                call.respond(
                    status = HttpStatusCode.InternalServerError,
                    message = ErrorRespons(cause.message)
                )
            }
        }
        routing {
            post("/token") {
                // Bruk INTEGRASJON_POSTMOTTAK_AZP som azp-claim når den er satt, slik at en
                // frittstående testapp for behandlingsflyt kan whiteliste denne verdien.
                val azp = System.getenv("INTEGRASJON_POSTMOTTAK_AZP") ?: "postmottak"
                val token = AzureTokenGen("postmottak", "postmottak")
                    .generate(isApp = true, azp = azp)
                call.respond(TestToken(access_token = token))
            }

            post("/token/exchange") {
                val body = call.receive<JsonNode>()
                @Suppress("LocalVariableName") val NAVident = JWTParser.parse(body["user_token"].asText())
                    .jwtClaimsSet
                    .getClaimAsString("NAVident")

                val token = AzureTokenGen(
                    issuer = body["identity_provider"].asText(),
                    audience = body["target"].asText(),
                ).generate(isApp = false, azp = "postmottak", navIdent = NAVident)

                call.respond(TestToken(access_token = token))
            }

            post("/introspect") {
                call.respond(mapOf("active" to true))
            }
        }
    }

    private fun Application.tilgangFake() {
        install(ContentNegotiation) {
            jackson()
        }
        install(StatusPages) {
            exception<Throwable> { call, cause ->
                this@tilgangFake.log.info(
                    "TILGANG :: Ukjent feil ved kall til '{}'",
                    call.request.local.uri,
                    cause
                )
                call.respond(
                    status = HttpStatusCode.InternalServerError,
                    message = ErrorRespons(cause.message)
                )
            }
        }
        routing {
            post("/tilgang/journalpost") {
                val request = call.receive<JournalpostTilgangRequest>()
                call.respond(TilgangResponse(request.journalpostId !in journalposterUtenLesetilgang))
            }
            post("/tilgang/person") {
                val request = call.receive<PersonTilgangRequest>()
                call.respond(TilgangResponse(request.personIdent !in personerUtenLesetilgang))
            }
        }
    }

    private fun Application.fssProxy() {
        install(ContentNegotiation) {
            jackson()
        }
        routing {
            post("/arena/nyesteaktivesak") {
                val forespørsel = call.receive<HentNyesteAktivSakRequest>()

                val testperson = TestPersoner.hentPerson(forespørsel.personident)

                when {
                    (testperson?.harAktivSakIArena == true) -> call.respondText("1234")
                    else -> call.respond(HttpStatusCode.NoContent)
                }
            }
            post("/arena/opprettoppgave") {
                val forespørsel = call.receive<ArenaOpprettOppgaveForespørsel>()
                FssOppgaver.oppgaver.compute(Ident(forespørsel.fnr)) { _, old -> (old ?: emptyList()) + forespørsel }
                call.respond(ArenaOpprettOppgaveRespons("OPG-1234", "SAK-5678"))
            }

            post("/arena/behandleKjoerelisteOgOpprettOppgave") {
                val forespørsel = call.receive<BehandleKjoerelisteOgOpprettOppgaveRequest>()

                call.respond(BehandleKjoerelisteOgOpprettOppgaveResponse(arenaSakId = "1234"))
            }
        }
    }

    private fun Application.eregFake() {
        install(ContentNegotiation) {
            jackson {
                registerModule(JavaTimeModule())
            }
        }
        routing {
            get("/api/v2/organisasjon") {
                call.respondText(ContentType.Text.Plain) {
                    ""
                }
            }
        }
    }


    @Suppress("PropertyName")
    data class TestToken(
        val access_token: String,
        val refresh_token: String = "very.secure.token",
        val id_token: String = "very.secure.token",
        val token_type: String = "token-type",
        val scope: String? = null,
        val expires_in: Int = 3599,
    )

    private fun genererHentPersonBolkRespons(body: String): String {
        val identer = finnIdenterIBody(body)

        if (identer.size == 2) {
            return """
                    { "data":
                    {"hentPersonBolk": [
                            {
                              "ident": "${identer[0]}",
                              "person": {
                                 "navn": [
                                   {
                                     "fornavn": "Ola",
                                     "mellomnavn": null,
                                     "etternavn": "Normann"
                                   }
                                 ],
                                 "folkeregisteridentifikator": [
                                    {
                                      "identifikasjonsnummer": "${identer[0]}"
                                    }
                                 ]
                              },
                              "code": "ok"
                            },
                            {
                              "ident": "${identer[1]}",
                              "person": null,
                              "code": "not_found"
                            }
                            ]
                    }}
                """.trimIndent()
        } else {
            return """
                    { "data":
                    {"hentPersonBolk": [
                            {
                              "ident": "${if (identer.isEmpty()) "1234568" else identer[0]}",
                              "person": {
                                 "navn": [
                                   {
                                     "fornavn": "Ola",
                                     "mellomnavn": null,
                                     "etternavn": "Normann"
                                   }
                                 ],
                                 "folkeregisteridentifikator": [
                                    {
                                      "identifikasjonsnummer": "${if (identer.isEmpty()) "1234568" else identer[0]}"
                                    }
                                 ]
                              },
                              "code": "ok"
                            }
                            ]
                    }}
                """.trimIndent()
        }
    }

    private fun genererHentPersonRespons(body: String): String {
        val person = TestPersoner.hentPerson(finnIdentIBody(body))
        val fødselsdato = person?.fødselsdato?.toLocalDate() ?: LocalDate.of(1990, 1, 1)
        val navn = person?.navn ?: Navn("Ola", null, "Normann")
        if (body.contains("foreldreansvar")) {
            check(body.contains("foreldreansvar(historikk: false)"))
        }
        if (body.contains("bostedsadresse")) {
            check(body.contains("bostedsadresse(historikk: false)"))
        }
        return """
            { "data":
            {"hentPerson": {
                    "navn": ${DefaultJsonMapper.toJson(listOf(navn))},
                    "foreldreansvar": ${DefaultJsonMapper.toJson(person?.foreldreansvar.orEmpty())},
                    "bostedsadresse": ${DefaultJsonMapper.toJson(person?.bostedsadresser.orEmpty())},
                    "foedselsdato": [
                        {
                            "foedselsdato": "$fødselsdato",
                            "metadata": {
                                "historisk": false
                            }
                        }
                    ]
                }
            }}
        """.trimIndent()
    }

    private fun genererHentAdressebeskytelseOgGeotilknytning(): String {
        return """
            {
              "data": {
                "hentPerson": {
                  "adressebeskyttelse": [{"gradering": "UGRADERT"}]
                },
                "hentGeografiskTilknytning": {
                  "gtType": "KOMMUNE",
                  "gtKommune": "3207",
                  "gtBydel": null,
                  "gtLand": null
                }
              }
            }
        """.trimIndent()
    }

    private fun genererHentIdenterRespons(body: String): String {
        val ident = finnIdentIBody(body)
        val person = TestPersoner.hentPerson(ident)
        return """
            { "data":
            {"hentIdenter": {
                    "identer": [
                        {
                            "ident": "${person?.aktivIdent()?.identifikator ?: ident}",
                            "historisk": false,
                            "gruppe": "FOLKEREGISTERIDENT"
                        },
                        {
                            "ident": "${person?.aktørId ?: "1234567898"}",
                            "historisk": false,
                            "gruppe": "AKTORID"
                        }
                    ]
                }
            }}
        """.trimIndent()
    }

    private fun finnIdentIBody(body: String): String {
        return body.substringAfter("\"ident\" :")
            .substringBefore("}")
            .substringBefore(",")
            .replace("\"", "")
            .trim()
    }

    private fun finnIdenterIBody(body: String): List<String> {
        return body.substringAfter("\"identer\" :")
            .substringBefore("}")
            .substringBefore(",")
            .replace("[", "")
            .replace("]", "")
            .replace("\"", "")
            .split(",")
            .map { it.replace("\n", "").trim() }
            .filter { it != "null" }
    }

}

private fun EmbeddedServer<*, *>.port(): Int {
    return runBlocking {
        this@port.engine.resolvedConnectors()
    }.first { it.type == ConnectorType.HTTP }
        .port
}
