package no.nav.aap.postmottak.forretningsflyt.steg.under18

import no.nav.aap.postmottak.faktagrunnlag.register.personopplysninger.Fødselsdato
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.flyt.steg.Fullført
import no.nav.aap.postmottak.gateway.BehandlingsflytGateway
import no.nav.aap.postmottak.gateway.BehandlingsflytSak
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.test.FakeUnleash
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryBehandlingRepository
import no.nav.aap.postmottak.test.inmemoryrepo.inMemoryRepositoryProvider
import no.nav.aap.postmottak.test.modell.TestKelvinSak
import no.nav.aap.postmottak.test.modell.TestPerson
import no.nav.aap.postmottak.test.modell.TestPersoner
import no.nav.aap.postmottak.under18.Under18Aldersgrunnlag
import no.nav.aap.postmottak.under18.Under18Aldersgruppe
import no.nav.aap.postmottak.under18.Under18Repository
import no.nav.aap.postmottak.under18.Under18SamtykkeVurdering
import no.nav.aap.postmottak.under18.Under18Søknadsgrunnlag
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.io.IOException
import java.time.LocalDate

@Fakes
class OpprettUnder18SakStegTest {
    private val gatewayProvider = defaultGatewayProvider { register<FakeUnleash>() }
    private val kelvin = gatewayProvider.provide<BehandlingsflytGateway>()
    private val under18Repository = inMemoryRepositoryProvider.provide<Under18Repository>()
    private val saksnummerRepository = inMemoryRepositoryProvider.provide<SaksnummerRepository>()
    private val journalpostService = JournalpostService.konstruer(inMemoryRepositoryProvider, gatewayProvider)

    @Test
    fun `gjenfinner Kelvin-saken etter tapt svar og lagrer saksnummeret`() {
        val (person, kontekst) = opprettTestdata()
        val taptSvar = object : BehandlingsflytGateway by kelvin {
            override fun finnEllerOpprettSak(ident: Ident, mottattDato: LocalDate): BehandlingsflytSak {
                val sak = kelvin.finnEllerOpprettSak(ident, mottattDato)
                if (kelvin.finnSaker(ident).isEmpty()) {
                    // Behold saksopprettelsen i faken selv om svaret går tapt.
                    TestPersoner.leggTil(
                        person.copy(
                            kelvinsaker = listOf(
                                TestKelvinSak(saksnummer = sak.saksnummer, periode = sak.periode)
                            )
                        )
                    )
                    throw IOException("Tapt Kelvin-svar")
                }
                return sak
            }
        }
        val steg = OpprettUnder18SakSteg(
            under18Repository, saksnummerRepository, taptSvar, journalpostService
        )

        assertThrows<IOException> { steg.utfør(kontekst) }
        val opprettetSak = kelvin.finnSaker(person.aktivIdent()).single()
        assertThat(saksnummerRepository.hentSakVurdering(kontekst.behandlingId)).isNull()

        assertThat(steg.utfør(kontekst)).isEqualTo(Fullført)

        assertThat(saksnummerRepository.hentSakVurdering(kontekst.behandlingId)?.saksnummer)
            .isEqualTo(opprettetSak.saksnummer)
    }

    private fun opprettTestdata(): Pair<TestPerson, FlytKontekst> {
        val fødselsdato = LocalDate.now().minusYears(18).plusDays(7)
        val person = TestPersoner.leggTil(TestPerson(fødselsdato = Fødselsdato(fødselsdato)))
        val journalpostId = TestJournalposter.leggTil {
            this.person = person
            papirsøknad()
            status = Journalstatus.JOURNALFOERT
        }.journalpostId()
        val journalpost = journalpostService.hentJournalpost(journalpostId)
        val behandlingId = InMemoryBehandlingRepository.opprettBehandling(journalpostId, TypeBehandling.Under18)
        under18Repository.lagreSøknadsgrunnlag(
            behandlingId, Under18Søknadsgrunnlag(journalpost.person.id, setOf(journalpostId))
        )
        under18Repository.lagreAldersgrunnlag(
            behandlingId, Under18Aldersgrunnlag(fødselsdato, Under18Aldersgruppe.SAMTYKKE)
        )
        under18Repository.lagreSamtykkevurdering(
            behandlingId, Under18SamtykkeVurdering(beggeForeldreSamtykket = true, samtykkeJournalpostIder = emptyList())
        )
        return person to InMemoryBehandlingRepository.hent(behandlingId).flytKontekst()
    }
}
