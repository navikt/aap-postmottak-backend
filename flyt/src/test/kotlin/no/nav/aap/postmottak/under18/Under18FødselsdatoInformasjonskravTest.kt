package no.nav.aap.postmottak.under18

import no.nav.aap.postmottak.faktagrunnlag.Informasjonskrav
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.gateway.Klokke
import no.nav.aap.postmottak.gateway.PersondataGateway
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.test.FakeUnleash
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.InMemoryUnder18Repository
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryBehandlingRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryJournalpostRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemorySaksnummerRepository
import no.nav.aap.postmottak.test.modell.TestPerson
import no.nav.aap.postmottak.test.modell.TestPersoner
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

@Fakes
class Under18FødselsdatoInformasjonskravTest {
    private val gatewayer = defaultGatewayProvider { register<FakeUnleash>() }
    private val under18Repository = InMemoryUnder18Repository
    private val journalpostRepository = InMemoryJournalpostRepository
    private val saksnummerRepository = InMemorySaksnummerRepository

    @Test
    fun `18-årsdag før saksopprettelse endrer aldersgruppen`() {
        val (person, kontekst) = opprettTestdata()
        val fødselsdato = person.fødselsdato.toLocalDate()
        val informasjonskrav = informasjonskrav(fødselsdato.plusYears(18))
        val input = informasjonskrav.klargjør(kontekst)
        val registerdata = Under18FødselsdatoInformasjonskrav.Registerdata(fødselsdato)

        val resultat = informasjonskrav.oppdater(input, registerdata, kontekst)

        assertThat(resultat).isEqualTo(Informasjonskrav.Endret.ENDRET)
        assertThat(under18Repository.hentAldersgrunnlag(kontekst.behandlingId)?.aldersgruppe)
            .isEqualTo(Under18Aldersgruppe.FYLT_18)
    }

    @Test
    fun `18-årsdag etter saksopprettelse beholder aldersgruppen`() {
        val (person, kontekst) = opprettTestdata()
        val fødselsdato = person.fødselsdato.toLocalDate()
        saksnummerRepository.lagreSakVurdering(kontekst.behandlingId, Saksvurdering("OPPRETTET-SAK"))
        val informasjonskrav = informasjonskrav(fødselsdato.plusYears(18))
        val input = informasjonskrav.klargjør(kontekst)
        val registerdata = Under18FødselsdatoInformasjonskrav.Registerdata(fødselsdato)

        val resultat = informasjonskrav.oppdater(input, registerdata, kontekst)

        assertThat(resultat).isEqualTo(Informasjonskrav.Endret.IKKE_ENDRET)
        assertThat(under18Repository.hentAldersgrunnlag(kontekst.behandlingId)?.aldersgruppe)
            .isEqualTo(Under18Aldersgruppe.SAMTYKKE)
    }

    private fun opprettTestdata(): Pair<TestPerson, FlytKontekst> {
        val person = TestPersoner.leggTil {}
        val journalpost = TestJournalposter.leggTil { this.person = person }.tilJournalpost()
        val behandlingId = InMemoryBehandlingRepository.opprettBehandling(
            journalpost.journalpostId, TypeBehandling.Under18
        )
        journalpostRepository.lagre(journalpost)
        under18Repository.lagreAldersgrunnlag(
            behandlingId, Under18Aldersgrunnlag(person.fødselsdato.toLocalDate(), Under18Aldersgruppe.SAMTYKKE)
        )
        return person to InMemoryBehandlingRepository.hent(behandlingId).flytKontekst()
    }

    private fun informasjonskrav(vurderingsdato: LocalDate) = Under18FødselsdatoInformasjonskrav(
        journalpostRepository,
        under18Repository,
        gatewayer.provide<PersondataGateway>(),
        object : Klokke {
            override fun dagensDato(): LocalDate = vurderingsdato
        },
        saksnummerRepository,
    )
}
