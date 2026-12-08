package no.nav.aap.fordeler.arena.jobber

import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import io.mockk.every
import io.mockk.mockk
import io.mockk.spyk
import io.mockk.verify
import no.nav.aap.fordeler.RegelRepository
import no.nav.aap.fordeler.Regelresultat
import no.nav.aap.motor.JobbInput
import no.nav.aap.postmottak.faktagrunnlag.register.PersonService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostService
import no.nav.aap.postmottak.gateway.DoksikkerhetsnettGateway
import no.nav.aap.postmottak.gateway.GosysOppgaveGateway
import no.nav.aap.postmottak.gateway.JournalpostFraDoksikkerhetsnett
import no.nav.aap.postmottak.gateway.JournalpostGateway
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.gateway.SafJournalpost
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.behandling.dokumenter.KanalFraKodeverk
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Person
import no.nav.aap.postmottak.joarkavstemmer.JoarkAvstemmer
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.klient.gosysoppgave.OpprettOppgaveRequest
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.GosysOppgaver
import no.nav.aap.postmottak.test.fakes.TestJournalPost
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.fakes.hoveddokument
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryBehandlingRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryPersonRepository
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.OffsetDateTime

@Fakes
class ManuellJournalføringJobbTest {
    private val gosysMock = mockk<GosysOppgaveGateway>(relaxed = true)
    private val journalpostServiceMock = mockk<JournalpostService>()

    private val manuellJournalføringJobb = ManuellJournalføringJobbUtfører(
        gosysMock,
        journalpostServiceMock,
    )

    @Test
    fun `klage får eksisterende behandlingstype uten behandlingstema`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.KLAGE.kode)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
        assertThat(oppgave.tildeltEnhetsnr).isEqualTo("4491")
    }

    @Test
    fun `anke beholder samme behandlingstype som klage`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.ANKE.kode)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
    }

    @Test
    fun `utlandsbrev får eksisterende behandlingstype`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.BREV_UTLAND.kode)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0106")
    }

    @Test
    fun `EØS egenerklæring får ikke behandlingsmetadata i Gosys`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.EGENERKLÆRING_AAP_EØS.kode)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isNull()
    }

    @Test
    fun `generisk klage og anke får klagekode uten behandlingstema`() {
        val oppgave = opprettJournalføringsoppgave("NAV 90-00.08")

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
    }

    @Test
    fun `generisk klage med standarddokumenter får klagetype`() {
        val journalpost = TestJournalposter.leggTil {
            brevkode = Brevkoder.KLAGE_ANKE
        }

        val oppgave = opprettJournalføringsoppgave(journalpost)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
    }

    @Test
    fun `skannet generisk klage med standarddokumenter får klagetype`() {
        val journalpost = TestJournalposter.leggTil {
            brevkode = Brevkoder.KLAGE_ANKE
            kanal = KanalFraKodeverk.SKAN_NETS
        }

        val oppgave = opprettJournalføringsoppgave(journalpost)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
    }

    @Test
    fun `ettersendelse av EØS egenerklæring får ikke behandlingsmetadata i Gosys`() {
        val oppgave = opprettJournalføringsoppgave("NAVe 11-03.08")

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isNull()
    }

    @Test
    fun `søknad får behandlingstype søknad uten behandlingstema`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.SØKNAD.kode)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0034")
    }

    @Test
    fun `ukjent brevkode får journalføringsoppgave uten behandlingstype`() {
        val oppgave = opprettJournalføringsoppgave("ukjent brevkode")

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isNull()
    }

    @Test
    fun `journalpostens behandlingstema kombineres ikke med Gosys behandlingstype`() {
        val oppgave = opprettJournalføringsoppgave(Brevkoder.KLAGE.kode, behandlingstema = "ab0364")

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0058")
    }

    @Test
    fun `gjenopprettet søknadsoppgave får behandlingstype søknad uten behandlingstema`() {
        val oppgave = opprettGjenopprettetJournalføringsoppgave(Brevkoder.SØKNAD.kode)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isEqualTo("ae0034")
    }

    @Test
    fun `gjenopprettet EØS oppgave får ikke behandlingsmetadata i Gosys`() {
        val oppgave = opprettGjenopprettetJournalføringsoppgave(Brevkoder.EGENERKLÆRING_AAP_EØS.kode)

        assertThat(oppgave.behandlingstema).isNull()
        assertThat(oppgave.behandlingstype).isNull()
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
    ): OpprettOppgaveRequest = opprettJournalføringsoppgave(
        TestJournalposter.leggTil {
            dokumenter = listOf(hoveddokument(brevkode, "Hoveddokument"))
        },
        behandlingstema
    )

    private fun opprettJournalføringsoppgave(
        testJournalpost: TestJournalPost,
        behandlingstema: String? = null
    ): OpprettOppgaveRequest {
        val journalpost = testJournalpost.tilJournalpost(behandlingstema = behandlingstema)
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

    private fun opprettGjenopprettetJournalføringsoppgave(brevkode: String): OpprettOppgaveRequest {
        val journalpost = TestJournalposter.leggTil {
            dokumenter = listOf(hoveddokument(brevkode, "Hoveddokument"))
        }
        val journalpostId = journalpost.journalpostId()
        val regelresultater = mutableMapOf(
            journalpostId to Regelresultat(emptyMap(), journalpostId.referanse, "ARENA")
        )
        val regelRepository = object : RegelRepository {
            override fun hentRegelresultat(journalpostId: JournalpostId) = regelresultater[journalpostId]
            override fun hentRegelresultat(innkommendeJournalpostId: Long, journalpostId: JournalpostId) =
                hentRegelresultat(journalpostId)
            override fun hentPersonerMedJournalpostVideresendtTilKelvin(): List<Person> = emptyList()
            override fun lagre(innkommendeJournalpostId: Long, regelresultat: Regelresultat) {
                regelresultater[JournalpostId(regelresultat.forJournalpost)] = regelresultat
            }
        }
        val doksikkerhetsnettGateway = object : DoksikkerhetsnettGateway {
            override fun finnMottatteJournalposterEldreEnn(antallDagerGamle: Int) = listOf(
                JournalpostFraDoksikkerhetsnett(
                    journalpostId = journalpostId.referanse,
                    journalStatus = "MOTTATT",
                    mottaksKanal = "NAV_NO",
                    tema = "AAP",
                    behandlingstema = "ab0014",
                    journalforendeEnhet = "4491",
                    datoOpprettet = OffsetDateTime.now().minusDays(10)
                )
            )
        }
        val gatewayProvider = defaultGatewayProvider()
        val avstemmer = JoarkAvstemmer(
            doksikkerhetsnettGateway,
            regelRepository,
            InMemoryBehandlingRepository,
            gatewayProvider.provide(),
            gatewayProvider.provide(),
            SimpleMeterRegistry()
        )

        avstemmer.avstem()

        return checkNotNull(GosysOppgaver.opprettedeOppgaver[journalpostId.toString()])
    }
}