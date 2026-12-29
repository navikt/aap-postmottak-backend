package no.nav.aap.postmottak.avklaringsbehov.løser

import no.nav.aap.lookup.repository.RepositoryProvider
import no.nav.aap.postmottak.SYSTEMBRUKER
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovKontekst
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovRepository
import no.nav.aap.postmottak.avklaringsbehov.løsning.AvklarUnder18SamtykkeLøsning
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.test.FakeUnleash
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryBehandlingRepository
import no.nav.aap.postmottak.test.inmemoryrepo.inMemoryRepositoryProvider
import no.nav.aap.postmottak.under18.Under18Aldersgrunnlag
import no.nav.aap.postmottak.under18.Under18Aldersgruppe
import no.nav.aap.postmottak.under18.Under18Repository
import no.nav.aap.postmottak.under18.Under18SamtykkeVurdering
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

@Fakes
class AvklarUnder18SamtykkeLøserTest {
    private val gatewayProvider = defaultGatewayProvider { register<FakeUnleash>() }

    @Test
    fun `manglende samtykke setter på vent til 18-årsdagen selv om den er mer enn tre uker unna`() {
        val attenårsdag = LocalDate.now().plusDays(40)
        medOppsett(fødselsdato = attenårsdag.minusYears(18)) {
            repositoryProvider, under18Repository, avklaringsbehovRepository, kontekst ->
            løs(repositoryProvider, kontekst, beggeForeldreSamtykket = false)

            assertThat(under18Repository.hentAktivSamtykkevurdering(kontekst.behandlingId))
                .isEqualTo(Under18SamtykkeVurdering(false))
            val vent = avklaringsbehovRepository.hentAvklaringsbehovene(kontekst.behandlingId)
                .hentVentepunkter()
                .single()

            assertThat(vent.definisjon).isEqualTo(Definisjon.VENT_PA_UNDER18_SAMTYKKE)
            assertThat(vent.frist()).isEqualTo(attenårsdag)
        }
    }

    @Test
    fun `godkjent samtykke oppretter ikke vent`() {
        medOppsett { repositoryProvider, under18Repository, avklaringsbehovRepository, kontekst ->
            løs(repositoryProvider, kontekst, beggeForeldreSamtykket = true)

            assertThat(under18Repository.hentAktivSamtykkevurdering(kontekst.behandlingId))
                .isEqualTo(Under18SamtykkeVurdering(true))
            assertThat(avklaringsbehovRepository.hentAvklaringsbehovene(kontekst.behandlingId).hentVentepunkter())
                .isEmpty()
        }
    }

    @Test
    fun `godkjent samtykke tar ikke behandlingen av vent direkte`() {
        medOppsett { repositoryProvider, _, avklaringsbehovRepository, kontekst ->
            løs(repositoryProvider, kontekst, beggeForeldreSamtykket = false)
            løs(repositoryProvider, kontekst, beggeForeldreSamtykket = true)

            assertThat(avklaringsbehovRepository.hentAvklaringsbehovene(kontekst.behandlingId).erSattPåVent()).isTrue()
        }
    }

    private fun medOppsett(
        fødselsdato: LocalDate = LocalDate.now().minusYears(18).plusDays(7),
        blokk: (
            RepositoryProvider,
            Under18Repository,
            AvklaringsbehovRepository,
            FlytKontekst,
        ) -> Unit,
    ) {
        val hovedjournalpost = TestJournalposter.leggTil {}
        val behandlingId = InMemoryBehandlingRepository.opprettBehandling(
            hovedjournalpost.journalpostId(), TypeBehandling.Under18
        )
        val kontekst = FlytKontekst(
            hovedjournalpost.journalpostId(),
            behandlingId,
            TypeBehandling.Under18,
        )
        val repositoryProvider = inMemoryRepositoryProvider
        val under18Repository = repositoryProvider.provide<Under18Repository>()
        under18Repository.lagreAldersgrunnlag(
            behandlingId, Under18Aldersgrunnlag(fødselsdato, Under18Aldersgruppe.vurder(fødselsdato, LocalDate.now()))
        )
        blokk(
            repositoryProvider,
            under18Repository,
            repositoryProvider.provide(),
            kontekst,
        )
    }

    private fun løs(
        repositoryProvider: RepositoryProvider,
        kontekst: FlytKontekst,
        beggeForeldreSamtykket: Boolean,
    ) {
        AvklarUnder18SamtykkeLøser.konstruer(repositoryProvider, gatewayProvider).løs(
            AvklaringsbehovKontekst(SYSTEMBRUKER, kontekst),
            AvklarUnder18SamtykkeLøsning(beggeForeldreSamtykket),
        )
    }
}
