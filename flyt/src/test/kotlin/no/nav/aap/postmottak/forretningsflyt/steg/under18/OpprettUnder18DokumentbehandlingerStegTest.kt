package no.nav.aap.postmottak.forretningsflyt.steg.under18

import no.nav.aap.motor.JobbInput
import no.nav.aap.postmottak.faktagrunnlag.register.PersonService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.flyt.steg.Fullført
import no.nav.aap.postmottak.gateway.DokarkivGateway
import no.nav.aap.postmottak.gateway.JournalpostGateway
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.gateway.MASKINELL_JOURNALFØRING_ENHET
import no.nav.aap.postmottak.gateway.PersondataGateway
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Journalpost
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.prosessering.ProsesserBehandlingJobbUtfører
import no.nav.aap.postmottak.test.FakeUnleash
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.InMemoryUnder18Repository
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryBehandlingRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryFlytJobbRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryJournalpostRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryPersonRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemorySaksnummerRepository
import no.nav.aap.postmottak.test.modell.TestPersoner
import no.nav.aap.postmottak.under18.Under18Søknadsgrunnlag
import no.nav.aap.postmottak.under18.finnPåKelvinSak
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.time.LocalDate

@Fakes
class OpprettUnder18DokumentbehandlingerStegTest {
    private val gatewayer = defaultGatewayProvider { register<FakeUnleash>() }
    private val saf = gatewayer.provide<JournalpostGateway>()
    private val dokarkiv = gatewayer.provide<DokarkivGateway>()
    private val persondata = gatewayer.provide<PersondataGateway>()
    private val behandlingRepository = InMemoryBehandlingRepository
    private val journalpostRepository = InMemoryJournalpostRepository
    private val saksnummerRepository = InMemorySaksnummerRepository
    private val flytjobbRepository = InMemoryFlytJobbRepository
    private val under18Repository = InMemoryUnder18Repository
    private val journalpostService = JournalpostService(saf, PersonService(InMemoryPersonRepository, persondata))

    private fun opprettTestdata(antallSøknader: Int = 1): Pair<List<Journalpost>, FlytKontekst> {
        val person = TestPersoner.leggTil {}
        val søknader = (1..antallSøknader).map { nummer ->
            TestJournalposter.leggTil {
                this.person = person
                papirsøknad()
                status = Journalstatus.JOURNALFOERT
                mottattTid = LocalDate.of(2026, 1, nummer).atStartOfDay()
            }.journalpostId().let(journalpostService::hentJournalpost)
        }
        val behandlingId =
            behandlingRepository.opprettBehandling(søknader.first().journalpostId, TypeBehandling.Under18)
        val flytkontekst = behandlingRepository.hent(behandlingId).flytKontekst()
        under18Repository.lagreSøknadsgrunnlag(
            behandlingId, Under18Søknadsgrunnlag(søknader.first().person.id, søknader.map { it.journalpostId }.toSet())
        )
        journalpostRepository.lagre(søknader.first())

        return søknader to flytkontekst
    }

    @Test
    fun `gjenfinner Dokarkiv-tilknytningen etter tapt svar`() {
        val (søknader, kontekst) = opprettTestdata()
        val behandlingId = kontekst.behandlingId
        val saksnummer = "ABC"

        saksnummerRepository.lagreSakVurdering(behandlingId, Saksvurdering(saksnummer))
        val taptSvar = object : DokarkivGateway by dokarkiv {
            override fun knyttTilAnnenSak(
                journalpost: Journalpost, fagsakId: String, journalfoerendeEnhet: String
            ): JournalpostId {
                dokarkiv.knyttTilAnnenSak(journalpost, fagsakId, journalfoerendeEnhet)
                throw IOException("Tapt Dokarkiv-svar")
            }
        }
        val steg = steg(taptSvar)

        assertThrows<IOException> { steg.utfør(kontekst) }
        val tilknyttetJournalpostId = tilknyttetJournalpost(søknader.single(), saksnummer)

        assertThat(steg.utfør(kontekst)).isEqualTo(Fullført)

        assertThat(tilknyttetJournalpost(søknader.single(), saksnummer)).isEqualTo(tilknyttetJournalpostId)
    }

    @Test
    fun `gjenbruker eksisterende dokumentbehandling uten å legge til en ny jobb`() {
        val (søknader, kontekst) = opprettTestdata()
        val behandlingId = kontekst.behandlingId
        val saksnummer = "CDE"

        saksnummerRepository.lagreSakVurdering(behandlingId, Saksvurdering(saksnummer))
        val nyId = dokarkiv.knyttTilAnnenSak(søknader.first(), saksnummer, MASKINELL_JOURNALFØRING_ENHET)
        journalpostRepository.lagre(journalpostService.hentJournalpost(nyId))
        val eksisterendeBehandlingId = behandlingRepository.opprettBehandling(nyId, TypeBehandling.DokumentHåndtering)
        saksnummerRepository.lagreSakVurdering(eksisterendeBehandlingId, Saksvurdering(saksnummer))
        val eksisterendeJobb =
            JobbInput(ProsesserBehandlingJobbUtfører).forBehandling(nyId.referanse, eksisterendeBehandlingId.id)
        flytjobbRepository.leggTil(eksisterendeJobb)

        assertThat(steg(dokarkiv).utfør(kontekst)).isEqualTo(Fullført)

        assertThat(behandlingRepository.hentAlleBehandlingerForJournalpost(nyId).map { it.id }).containsExactly(
            eksisterendeBehandlingId
        )
        assertThat(flytjobbRepository.hentJobberForBehandling(eksisterendeBehandlingId.id))
            .containsExactly(eksisterendeJobb)
    }

    @Test
    fun `oppretter en dokumentbehandling for hver søknad`() {
        val (søknader, kontekst) = opprettTestdata(antallSøknader = 2)
        val saksnummer = "FLERE-SØKNADER"
        saksnummerRepository.lagreSakVurdering(kontekst.behandlingId, Saksvurdering(saksnummer))

        assertThat(steg(dokarkiv).utfør(kontekst)).isEqualTo(Fullført)

        søknader.forEach { søknad ->
            val journalpostId = tilknyttetJournalpost(søknad, saksnummer)
            val dokumentbehandling = behandlingRepository.hentAlleBehandlingerForJournalpost(journalpostId).single()
            assertThat(dokumentbehandling.typeBehandling).isEqualTo(TypeBehandling.DokumentHåndtering)
            assertThat(saksnummerRepository.hentSakVurdering(dokumentbehandling.id)?.saksnummer).isEqualTo(saksnummer)
            assertThat(journalpostRepository.hentHvisEksisterer(dokumentbehandling.id)?.journalpostId)
                .isEqualTo(journalpostId)
            assertThat(flytjobbRepository.hentJobberForBehandling(dokumentbehandling.id.id)).hasSize(1)
        }
    }

    private fun steg(dokarkivGateway: DokarkivGateway) = OpprettUnder18DokumentbehandlingerSteg(
        under18Repository,
        saksnummerRepository,
        behandlingRepository,
        journalpostRepository,
        flytjobbRepository,
        journalpostService,
        saf,
        dokarkivGateway
    )

    private fun tilknyttetJournalpost(søknad: Journalpost, saksnummer: String): JournalpostId {
        val tilknyttede = saf.hentTilknyttedeJournalposter(søknad.hoveddokument.dokumentInfoId)
        return checkNotNull(
            tilknyttede.finnPåKelvinSak(
                søknad.journalpostId, søknad.dokumenter.map { it.dokumentInfoId.dokumentInfoId }.toSet(), saksnummer
            )
        )
    }
}
