package no.nav.aap.fordeler.arena.jobber

import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import no.nav.aap.motor.JobbInput
import no.nav.aap.postmottak.faktagrunnlag.register.PersonService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostService
import no.nav.aap.postmottak.gateway.GosysOppgaveGateway
import no.nav.aap.postmottak.gateway.JournalpostGateway
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.gateway.SafJournalpost
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.klient.gosysoppgave.OpprettOppgaveRequest
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.GosysOppgaver
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.fakes.hoveddokument
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryPersonRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@Fakes
class ManuellJournalføringJobbTest {
    private val gosysMock = mockk<GosysOppgaveGateway>(relaxed = true)
    private val journalpostServiceMock = mockk<JournalpostService>()

    private val manuellJournalføringJobb = ManuellJournalføringJobbUtfører(
        gosysMock,
        journalpostServiceMock,
    )

    @Test
    fun `klage får eksisterende behandlingstype og AAP som standard behandlingstema`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.KLAGE.kode)

        assertThat(oppgave.behandlingstema).isEqualTo("ab0014")
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
        assertThat(oppgave.tildeltEnhetsnr).isEqualTo("4491")
    }

    @Test
    fun `anke beholder samme behandlingstype som klage`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.ANKE.kode)

        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
    }

    @Test
    fun `utlandsbrev får eksisterende behandlingstype`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.BREV_UTLAND.kode)

        assertThat(oppgave.behandlingstype).isEqualTo("ae0106")
    }

    @Test
    fun `EØS egenerklæring får eksisterende behandlingstype`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.EGENERKLÆRING_AAP_EØS.kode)

        assertThat(oppgave.behandlingstype).isEqualTo("ae0237")
    }

    @Test
    fun `generisk klage og anke får klagekode og AAP som behandlingstema`() {
        val oppgave = opprettJournalføringsoppgave("NAV 90-00.08")

        assertThat(oppgave.behandlingstema).isEqualTo("ab0014")
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
    }

    @Test
    fun `ettersendelse av EØS egenerklæring får EØS kode og AAP som behandlingstema`() {
        val oppgave = opprettJournalføringsoppgave("NAVe 11-03.08")

        assertThat(oppgave.behandlingstema).isEqualTo("ab0014")
        assertThat(oppgave.behandlingstype).isEqualTo("ae0237")
    }

    @Test
    fun `søknad uten behandlingstype får fortsatt journalføringsoppgave`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.SØKNAD.kode)

        assertThat(oppgave.behandlingstema).isEqualTo("ab0014")
        assertThat(oppgave.behandlingstype).isNull()
    }

    @Test
    fun `ukjent brevkode får journalføringsoppgave uten behandlingstype`() {
        val oppgave = opprettJournalføringsoppgave("ukjent brevkode")

        assertThat(oppgave.behandlingstema).isEqualTo("ab0014")
        assertThat(oppgave.behandlingstype).isNull()
    }

    @Test
    fun `behandlingstema fra journalposten beholdes`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.KLAGE.kode, behandlingstema = "ab0364")

        assertThat(oppgave.behandlingstema).isEqualTo("ab0364")
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
    }

    @Test
    fun `Skal opprette fordelingsoppgave hvis oppretting av journalføringsoppgave har feilet 3 ganger`() {
        val journalpost = TestJournalposter.leggTil {
            status = Journalstatus.MOTTATT
        }.tilJournalpost()
        every { journalpostServiceMock.hentJournalpost(any()) } returns journalpost
        every {gosysMock.finnOppgaverForJournalpost(any(), any(), any())} returns emptyList()
        
        val kontekst =   ArenaVideresenderKontekst(
            journalpostId = JournalpostId(1),
            innkommendeJournalpostId = 1L,
            ident = Ident("123"),
            hoveddokumenttittel = "Hoveddokument",
            vedleggstitler = listOf("Vedlegg"),
            navEnhet = "4491"
        )
        val jobbinput = spyk(JobbInput(ManuellJournalføringJobbUtfører).medArenaVideresenderKontekst(kontekst))
        every { jobbinput.antallRetriesForsøkt() } returns 3
        manuellJournalføringJobb.utfør(jobbinput)
        
        verify(exactly = 1) {gosysMock.opprettFordelingsOppgaveHvisIkkeEksisterer(any(), any(), kontekst.ident, any())}
    }

    private fun opprettJournalføringsoppgave(
        brevkode: String,
        behandlingstema: String? = null
    ): OpprettOppgaveRequest {
        val journalpost = TestJournalposter.leggTil {
            dokumenter = listOf(hoveddokument(brevkode, "Hoveddokument"))
        }.tilJournalpost().copy(behandlingstema = behandlingstema)
        val gatewayProvider = defaultGatewayProvider()
        val safGateway = gatewayProvider.provide<JournalpostGateway>()
        val journalpostGateway = object : JournalpostGateway by safGateway {
            override fun hentJournalpost(journalpostId: JournalpostId): SafJournalpost =
                safGateway.hentJournalpost(journalpostId).copy(behandlingstema = behandlingstema)
        }
        val jobb = ManuellJournalføringJobbUtfører(
            gatewayProvider.provide(),
            JournalpostService(
                journalpostGateway,
                PersonService(InMemoryPersonRepository, gatewayProvider.provide())
            )
        )
        val kontekst = ArenaVideresenderKontekst(
            journalpostId = journalpost.journalpostId,
            innkommendeJournalpostId = 1L,
            ident = journalpost.person.aktivIdent(),
            hoveddokumenttittel = journalpost.getHoveddokumenttittel(),
            vedleggstitler = journalpost.getVedleggTitler(),
            navEnhet = "4491"
        )
        val jobbinput = JobbInput(ManuellJournalføringJobbUtfører).medArenaVideresenderKontekst(kontekst)

        jobb.utfør(jobbinput)

        return checkNotNull(GosysOppgaver.opprettedeOppgaver[journalpost.journalpostId.toString()])
    }
}