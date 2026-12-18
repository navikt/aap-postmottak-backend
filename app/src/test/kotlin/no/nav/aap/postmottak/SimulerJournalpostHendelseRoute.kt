package no.nav.aap.postmottak

import com.papsign.ktor.openapigen.route.path.normal.NormalOpenAPIRoute
import com.papsign.ktor.openapigen.route.path.normal.post
import com.papsign.ktor.openapigen.route.response.respondWithStatus
import com.papsign.ktor.openapigen.route.route
import io.ktor.http.HttpStatusCode
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.komponenter.httpklient.exception.UgyldigForespørselException
import no.nav.aap.komponenter.repository.RepositoryRegistry
import no.nav.aap.postmottak.faktagrunnlag.register.personopplysninger.Fødselsdato
import no.nav.aap.postmottak.gateway.Bostedsadresse
import no.nav.aap.postmottak.gateway.Foreldreansvar
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.gateway.Navn
import no.nav.aap.postmottak.gateway.Vegadresse
import no.nav.aap.postmottak.journalpostogbehandling.behandling.dokumenter.KanalFraKodeverk
import no.nav.aap.postmottak.mottak.JOARK_TOPIC
import no.nav.aap.postmottak.mottak.JoarkKafkaHandler
import no.nav.aap.postmottak.mottak.JournalfoeringHendelseAvro
import no.nav.aap.postmottak.mottak.kafka.config.SchemaRegistryConfig
import no.nav.aap.postmottak.mottak.kafka.config.SslConfig
import no.nav.aap.postmottak.mottak.kafka.config.StreamsConfig
import no.nav.aap.postmottak.test.fakes.TestJournalPost
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.modell.TestPerson
import no.nav.aap.postmottak.test.modell.TestPersoner
import no.nav.joarkjournalfoeringhendelser.JournalfoeringHendelseRecord
import org.apache.kafka.common.serialization.Serdes
import org.apache.kafka.streams.TopologyTestDriver
import org.slf4j.LoggerFactory
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import javax.sql.DataSource

private val log = LoggerFactory.getLogger("no.nav.aap.postmottak.SimulerJournalpostHendelseRoute")

/**
 * Forhåndsdefinerte scenarioer som dekker de vanligste [no.nav.aap.postmottak.test.fakes.TestJournalPostBuilder]-
 * oppsettene, slik at man enkelt kan simulere de samme journalpostene lokalt som i tester.
 */
enum class SimulertJournalpostScenario {
    // Digital legeerklæring. Dette er standardoppsettet til TestJournalPostBuilder (brevkode LEGEERKLÆRING).
    LEGEERKLÆRING,

    // Tilsvarer TestJournalPostBuilder.digitalSøknad().
    DIGITAL_SØKNAD,

    // Tilsvarer TestJournalPostBuilder.papirsøknad().
    PAPIRSØKNAD,

    ANNET_RELEVANT_DOKUMENT,

    // Tilsvarer TestJournalPostBuilder.utenlandsoppholdsøknad(): digital søknad om AAP under opphold i
    // utlandet (brevkode NAV 11-03.07, kanal NAV_NO). Digitaliseres automatisk når toggle
    // AutomatiskJournalforingSoknadUtland er på og ender som SØKNAD_UTENLANDSOPPHOLD i Kelvin.
    SØKNAD_UTENLANDSOPPHOLD,

    // Tilsvarer TestJournalPostBuilder.medUtenlandskOrgnr(). NB: Kelvin krever at journalposter med
    // orgnr som bruker allerede er journalført (se JournalpostInformasjonskrav), så journalpostStatus
    // må settes til JOURNALFOERT for at behandlingen skal gå gjennom flyten uten feil.
    UTENLANDSK_ORGNR,
}

/**
 * Kun for lokal testing i TestApp: simulerer en journalføringshendelse fra Kafka uten å trenge en
 * ekte Kafka-broker. Kjører den samme topologien (filtrering + fordelingslogikk) som
 * [no.nav.aap.postmottak.mottak.kafka.MottakStream] ville gjort i prod, men via en
 * [TopologyTestDriver] mot den ekte lokale databasen og de vanlige fakene.
 *
 * Registrerer i tillegg journalposten (og evt. person/fnr) i [TestJournalposter] slik at de andre
 * fakene (SAF, NOM, PDL) svarer konsistent på oppslag for denne journalpostId-en, på samme måte
 * som når en journalpost opprettes via `TestJournalposter.leggTil { ... }` i tester.
 *
 */
data class SimulerJournalpostHendelseRequest(
    val journalpostId: Long,
    // Fødselsnummeret journalposten skal knyttes til. Dersom denne ikke settes opprettes det
    // automatisk en ny testperson (se TestJournalposter.leggTil). Brukes ikke ved scenario UTENLANDSK_ORGNR.
    val fnr: String? = null,
    val fødselsdato: LocalDate? = null,
    val tema: String = "AAP",
    val temaGammelt: String? = null,
    val journalpostStatus: String = "MOTTATT",
    val hendelsesType: String = "JournalpostMottatt",
    // Se [SimulertJournalpostScenario] for hva de ulike scenarioene setter opp
    // (brevkode, kanal, digital/papir-dokumenter osv.).
    val scenario: SimulertJournalpostScenario = SimulertJournalpostScenario.LEGEERKLÆRING,
    val registreringsdato: LocalDate? = null,
)

fun NormalOpenAPIRoute.simulerJournalpostHendelseApi(
    dataSource: DataSource,
    repositoryRegistry: RepositoryRegistry,
    gatewayProvider: GatewayProvider,
) {
    route("/test/simulerJournalpostHendelse") {
        post<Unit, Unit, SimulerJournalpostHendelseRequest> { _, request ->
            log.info("Simulerer journalføringshendelse for journalpostId={}", request.journalpostId)

            val journalpost = registrerTestJournalpost(request)
            simulerJournalpostHendelse(dataSource, repositoryRegistry, gatewayProvider, request, journalpost.kanal)

            respondWithStatus(HttpStatusCode.NoContent)
        }
    }
}

internal fun registrerTestJournalpost(request: SimulerJournalpostHendelseRequest): TestJournalPost {
    return TestJournalposter.leggTil {
        journalpostId = request.journalpostId
        fnr = request.fnr
        request.fødselsdato?.let { dato ->
            if (fnr != null || request.scenario == SimulertJournalpostScenario.UTENLANDSK_ORGNR) {
                throw UgyldigForespørselException("Fødselsdato kan bare velges for en ny testperson.")
            }
            if (dato.isAfter(LocalDate.now())) {
                throw UgyldigForespørselException("Fødselsdato kan ikke være i fremtiden.")
            }
            person = opprettTestperson(dato)
        }
        tema = request.tema
        status = Journalstatus.valueOf(request.journalpostStatus)
        when (request.scenario) {
            // Standardoppsettet til builderen er allerede en digital legeerklæring.
            SimulertJournalpostScenario.LEGEERKLÆRING -> Unit
            SimulertJournalpostScenario.DIGITAL_SØKNAD -> digitalSøknad()
            SimulertJournalpostScenario.PAPIRSØKNAD -> papirsøknad()
            SimulertJournalpostScenario.ANNET_RELEVANT_DOKUMENT -> annetRelevantPapirdokument()
            SimulertJournalpostScenario.SØKNAD_UTENLANDSOPPHOLD -> utenlandsoppholdsøknad()
            SimulertJournalpostScenario.UTENLANDSK_ORGNR -> medUtenlandskOrgnr()
        }
        val nå = LocalDateTime.now()
        mottattTid = request.registreringsdato?.atTime(nå.toLocalTime()) ?: nå
    }
}

private fun opprettTestperson(fødselsdato: LocalDate): TestPerson {
    val barn = TestPerson(fødselsdato = Fødselsdato(fødselsdato))
    val foreldreansvar = if (fødselsdato.plusYears(18).isAfter(LocalDate.now())) {
        listOf("Kari", "Per").map { fornavn ->
            val forelder = TestPersoner.leggTil(TestPerson(
                fødselsdato = Fødselsdato(fødselsdato.minusYears(30)),
                navn = Navn(fornavn, null, "Normann"),
                bostedsadresser = listOf(
                    Bostedsadresse(vegadresse = Vegadresse("4", null, "Testveien", null, "0001"))
                ),
            ))
            Foreldreansvar(
                ansvar = "felles",
                ansvarlig = forelder.aktivIdent().identifikator,
                ansvarssubjekt = barn.aktivIdent().identifikator,
                ansvarligUtenIdentifikator = null,
            )
        }
    } else {
        emptyList()
    }
    return TestPersoner.leggTil(barn.copy(foreldreansvar = foreldreansvar))
}

private fun simulerJournalpostHendelse(
    dataSource: DataSource,
    repositoryRegistry: RepositoryRegistry,
    gatewayProvider: GatewayProvider,
    request: SimulerJournalpostHendelseRequest,
    kanal: KanalFraKodeverk,
) {
    val config = StreamsConfig(
        applicationId = "postmottak-simuler-lokalt",
        brokers = "localhost:9092",
        ssl = SslConfig(truststorePath = "", keystorePath = "", credstorePsw = ""),
        schemaRegistry = SchemaRegistryConfig(url = "mock://postmottak-testapp", user = "", password = ""),
    )

    val joarkKafkaHandler = JoarkKafkaHandler(config, dataSource, repositoryRegistry, gatewayProvider)
    val topologyTestDriver = TopologyTestDriver(joarkKafkaHandler.topology, config.streamsProperties())

    val record = JournalfoeringHendelseRecord.newBuilder().apply {
        hendelsesId = UUID.randomUUID().toString()
        versjon = 1
        hendelsesType = request.hendelsesType
        journalpostId = request.journalpostId
        temaGammelt = request.temaGammelt ?: request.tema
        temaNytt = request.tema
        journalpostStatus = request.journalpostStatus
        mottaksKanal = kanal.name
        kanalReferanseId = ""
        behandlingstema = ""
    }.build()

    topologyTestDriver.createInputTopic(
        JOARK_TOPIC,
        Serdes.String().serializer(),
        JournalfoeringHendelseAvro(config).avroserdes.serializer()
    ).pipeInput(UUID.randomUUID().toString(), record)

    topologyTestDriver.close()
}
