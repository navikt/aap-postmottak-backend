package no.nav.aap.postmottak.klient.gosysoppgave

import no.nav.aap.komponenter.config.requiredConfigForKey
import no.nav.aap.komponenter.gateway.Factory
import no.nav.aap.komponenter.httpklient.httpclient.ClientConfig
import no.nav.aap.komponenter.httpklient.httpclient.RestClient
import no.nav.aap.komponenter.httpklient.httpclient.get
import no.nav.aap.komponenter.httpklient.httpclient.request.GetRequest
import no.nav.aap.komponenter.httpklient.httpclient.request.PatchRequest
import no.nav.aap.komponenter.httpklient.httpclient.request.PostRequest
import no.nav.aap.komponenter.httpklient.httpclient.tokenprovider.azurecc.AzureM2MTokenProvider
import no.nav.aap.postmottak.GosysOperasjon
import no.nav.aap.postmottak.JournalføringsType
import no.nav.aap.postmottak.PrometheusProvider
import no.nav.aap.postmottak.gateway.GosysOppgaveGateway
import no.nav.aap.postmottak.gateway.Oppgavetype
import no.nav.aap.postmottak.gateway.Statuskategori
import no.nav.aap.postmottak.gosysKall
import no.nav.aap.postmottak.journalføringCounter
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import org.slf4j.LoggerFactory
import java.net.URI

/**
 * https://oppgave.intern.dev.nav.no/ for Swagger
 */
class GosysOppgaveKlient : GosysOppgaveGateway {
    private val log = LoggerFactory.getLogger(javaClass)

    private val url = URI.create(requiredConfigForKey("INTEGRASJON_OPPGAVEAPI_URL"))
    val config = ClientConfig(
        scope = requiredConfigForKey("INTEGRASJON_OPPGAVEAPI_SCOPE"),
    )
    private val client = RestClient.withDefaultResponseHandler(
        config = config,
        tokenProvider = AzureM2MTokenProvider,
        prometheus = PrometheusProvider.prometheus
    )

    companion object : Factory<GosysOppgaveKlient> {
        private val gosysOppgaveKlient by lazy { GosysOppgaveKlient() }
        override fun konstruer(): GosysOppgaveKlient = gosysOppgaveKlient
    }

    override fun opprettEndreTemaOppgaveHvisIkkeEksisterer(
        journalpostId: JournalpostId,
        personident: String,
        journalførendeEnhet: String?
    ) {
        opprettOppgaveHvisIkkeEksisterer(
            OpprettOppgaveRequest(
                oppgavetype = Oppgavetype.JOURNALFØRING.verdi,
                journalpostId = journalpostId.toString(),
                personident = personident,
                tildeltEnhetsnr = journalførendeEnhet,
                fristFerdigstillelse = finnStandardOppgavefrist(),
                beskrivelse = "Et dokument med feil tema har dukket opp hos AAP. Hjelp dokumentet på veien til sin rette mottaker"
            )
        )
    }

    private fun opprettOppgaveHvisIkkeEksisterer(oppgaveRequest: OpprettOppgaveRequest) {
        val oppgaver = finnOppgaverForJournalpost(
            journalpostId = JournalpostId(oppgaveRequest.journalpostId.toLong()),
            oppgavetyper = listOf(Oppgavetype.JOURNALFØRING, Oppgavetype.FORDELING),
            tema = null,
            statuskategori = Statuskategori.AAPEN
        )

        if (oppgaver.isNotEmpty()) {
            log.info("Åpen oppgave for journalpost ${oppgaveRequest.journalpostId} finnes allerede - oppretter ingen ny")
            return
        }

        log.info("Oppretter oppgave (${oppgaveRequest.oppgavetype}) for journalpost ${oppgaveRequest.journalpostId} i Gosys.")

        val path = url.resolve("/api/v1/oppgaver")
        val request = PostRequest(oppgaveRequest)

        try {
            PrometheusProvider.prometheus.gosysKall(GosysOperasjon.OPPRETT_OPPGAVE).increment()
            client.post(path, request) { _, _ -> }
        } catch (e: Exception) {
            log.warn("Feil mot oppgaveApi under opprettelse av oppgave: ${e.message}", e)
            throw e
        }

        if (oppgaveRequest.oppgavetype == Oppgavetype.JOURNALFØRING.verdi) {
            PrometheusProvider.prometheus.journalføringCounter(
                type = JournalføringsType.jfr,
                enhet = oppgaveRequest.tildeltEnhetsnr
            )
                .increment()
        } else if (oppgaveRequest.oppgavetype == Oppgavetype.FORDELING.verdi) {
            PrometheusProvider.prometheus.journalføringCounter(type = JournalføringsType.fdr).increment()
        }
    }

    override fun finnOppgaverForJournalpost(
        journalpostId: JournalpostId, oppgavetyper: List<Oppgavetype>, tema: String?, statuskategori: Statuskategori
    ): List<Long> {
        log.info("Finn oppgaver for journalpost: $journalpostId")
        val oppgaveparams = oppgavetyper.joinToString(separator = "") { "&oppgavetype=${it.verdi}" }
        val temaparams = if (tema != null) "&tema=$tema" else ""
        val path =
            url.resolve("/api/v1/oppgaver?journalpostId=$journalpostId$oppgaveparams$temaparams&statuskategori=${statuskategori.name}")

        PrometheusProvider.prometheus.gosysKall(GosysOperasjon.FINN_OPPGAVER).increment()
        return client.get<FinnOppgaverResponse>(path, GetRequest())?.oppgaver?.map { it.id } ?: emptyList()
    }

    override fun ferdigstillOppgave(oppgaveId: Long) {
        log.info("Ferdigstiller oppgave $oppgaveId")
        val path = url.resolve("/api/v1/oppgaver/$oppgaveId")

        val request = PatchRequest(FerdigstillOppgaveRequest())

        try {
            PrometheusProvider.prometheus.gosysKall(GosysOperasjon.FERDIGSTILL_OPPGAVE).increment()
            client.patch(path, request) { _, _ -> }
        } catch (e: Exception) {
            log.warn("Feil mot oppgaveApi under lukking av oppgave: ${e.message}", e)
        }
    }

    override fun opprettJournalføringsOppgaveHvisIkkeEksisterer(
        journalpostId: JournalpostId,
        personIdent: Ident?,
        beskrivelse: String,
        tildeltEnhetsnr: String?,
        behandlingstema: String?,
        behandlingstype: String?
    ) {
        opprettOppgaveHvisIkkeEksisterer(
            OpprettOppgaveRequest(
                oppgavetype = Oppgavetype.JOURNALFØRING.verdi,
                journalpostId = journalpostId.toString(),
                personident = personIdent?.identifikator,
                beskrivelse = beskrivelse,
                tildeltEnhetsnr = tildeltEnhetsnr,
                behandlingstema = behandlingstema,
                behandlingstype = behandlingstype,
                fristFerdigstillelse = finnStandardOppgavefrist()
            )
        )
    }

    override fun opprettFordelingsOppgaveHvisIkkeEksisterer(
        journalpostId: JournalpostId,
        orgnr: String?,
        personIdent: Ident?,
        beskrivelse: String
    ) =
        opprettOppgaveHvisIkkeEksisterer(
            OpprettOppgaveRequest(
                oppgavetype = Oppgavetype.FORDELING.verdi,
                journalpostId = journalpostId.toString(),
                personident = personIdent?.identifikator,
                orgnr = orgnr,
                beskrivelse = beskrivelse,
                fristFerdigstillelse = finnStandardOppgavefrist()
            )
        )
}

data class FinnOppgaverResponse(
    val oppgaver: List<Oppgave>
)

data class Oppgave(
    val id: Long,
)