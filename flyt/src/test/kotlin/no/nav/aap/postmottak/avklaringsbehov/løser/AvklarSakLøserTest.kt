package no.nav.aap.postmottak.avklaringsbehov.løser

import io.mockk.Called
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.verify
import kotlin.random.Random
import no.nav.aap.komponenter.httpklient.exception.UgyldigForespørselException
import no.nav.aap.komponenter.verdityper.Bruker
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovKontekst
import no.nav.aap.postmottak.avklaringsbehov.AvslagException
import no.nav.aap.postmottak.avklaringsbehov.løsning.AvklarSaksnummerLøsning
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.gateway.AvsenderMottakerDto
import no.nav.aap.postmottak.gateway.BehandlingsflytGateway
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

internal class AvklarSakLøserTest {

    private val saksnummerRepository = mockk<SaksnummerRepository>()
    private val journalpostRepository = mockk<JournalpostRepository>()
    private val behandlingsflytGateway = mockk<BehandlingsflytGateway>()

    private val avklarSakLøser =
        AvklarSakLøser(saksnummerRepository, journalpostRepository, behandlingsflytGateway)


    @Test
    fun `Skal kaste feil AvslagException hvis opprettNySak=true og det eksisterer avslag på tidligere behandling`() {
        val kontekst = opprettKontekst()
        val løsning = AvklarSaksnummerLøsning(null, opprettNySak = true)

        every { saksnummerRepository.eksistererAvslagPåTidligereBehandling(any()) } returns true

        assertThrows<AvslagException> {
            avklarSakLøser.løs(kontekst, løsning)
        }
    }

    @Test
    fun `Opprett ny sak fungerer som forventet`() {
        val kontekst = opprettKontekst()
        val løsning = AvklarSaksnummerLøsning(null, opprettNySak = true)
        val ident = "01020312345"

        every { saksnummerRepository.eksistererAvslagPåTidligereBehandling(kontekst.kontekst.behandlingId) } returns false
        every { journalpostRepository.hentHvisEksisterer(kontekst.kontekst.behandlingId) } returns mockk {
            every { hoveddokumentbrevkode } returns "Ukjent"
            every { erSøknad() } returns true
            every { person.aktivIdent().identifikator } returns ident
            every { mottattDato } returns mockk()
        }
        every { behandlingsflytGateway.finnEllerOpprettSak(any(), any()) } returns mockk {
            every { saksnummer } returns "99999"
        }
        justRun { saksnummerRepository.lagreSakVurdering(any(), any()) }

        val result = avklarSakLøser.løs(kontekst, løsning)

        assertTrue(result.begrunnelse.contains("Dokument er tildelt sak"))

        verify(exactly = 1) {
            behandlingsflytGateway.finnEllerOpprettSak(Ident(ident), any())

            saksnummerRepository.lagreSakVurdering(
                behandlingId = kontekst.kontekst.behandlingId,
                saksvurdering = Saksvurdering(
                    saksnummer = "99999",
                    generellSak = false,
                    opprettetNy = true,
                    journalposttittel = løsning.journalposttittel,
                    avsenderMottaker = løsning.avsenderMottaker,
                    dokumenter = løsning.dokumenter,
                )
            )
        }
    }

    @Test
    fun `Skal lagre vurdering på eksisterende sak`() {
        val kontekst = opprettKontekst()
        val avsenderMottaker = AvsenderMottakerDto(
            id = "123456789",
            idType = AvsenderMottakerDto.IdType.ORGNR,
            navn = "Organisasjon",
        )
        val løsning = AvklarSaksnummerLøsning(
            "12345",
            opprettNySak = false,
            avsenderMottaker = avsenderMottaker,
        )

        justRun { saksnummerRepository.lagreSakVurdering(kontekst.kontekst.behandlingId, any()) }

        val result = avklarSakLøser.løs(kontekst, løsning)

        assertTrue(result.begrunnelse.contains("Dokument er tildelt sak"))
        verify(exactly = 1) {
            saksnummerRepository.lagreSakVurdering(
                behandlingId = kontekst.kontekst.behandlingId,
                saksvurdering = Saksvurdering(
                    saksnummer = løsning.saksnummer,
                    generellSak = false,
                    opprettetNy = false,
                    journalposttittel = løsning.journalposttittel,
                    avsenderMottaker = avsenderMottaker,
                    dokumenter = løsning.dokumenter,
                )
            )
        }
    }

    @ParameterizedTest
    @ValueSource(strings = ["12345678", "1234567890", "12345678a"])
    fun `ugyldig organisasjonsnummer avvises før vurderingen lagres`(organisasjonsnummer: String) {
        val kontekst = opprettKontekst()
        val løsning = AvklarSaksnummerLøsning(
            "12345",
            avsenderMottaker = AvsenderMottakerDto(
                id = organisasjonsnummer,
                idType = AvsenderMottakerDto.IdType.ORGNR,
                navn = "Organisasjon",
            ),
        )

        assertThatThrownBy { avklarSakLøser.løs(kontekst, løsning) }
            .isInstanceOf(UgyldigForespørselException::class.java)
            .hasMessage("Organisasjonsnummer må bestå av 9 siffer.")

        verify { saksnummerRepository wasNot Called }
        verify { behandlingsflytGateway wasNot Called }
    }

    @ParameterizedTest
    @ValueSource(strings = ["1234567890", "123456789012", "1234567890a", "123456 78901"])
    fun `ugyldig fødselsnummer avvises før vurderingen lagres`(fødselsnummer: String) {
        val kontekst = opprettKontekst()
        val løsning = AvklarSaksnummerLøsning(
            "12345",
            avsenderMottaker = AvsenderMottakerDto(
                id = fødselsnummer,
                idType = AvsenderMottakerDto.IdType.FNR,
                navn = "Person",
            ),
        )

        assertThatThrownBy { avklarSakLøser.løs(kontekst, løsning) }
            .isInstanceOf(UgyldigForespørselException::class.java)
            .hasMessage("Fødselsnummer må bestå av 11 siffer.")

        verify { saksnummerRepository wasNot Called }
        verify { behandlingsflytGateway wasNot Called }
    }

    @Test
    fun `organisasjonsnummer uten id avvises før vurderingen lagres`() {
        val kontekst = opprettKontekst()
        val løsning = AvklarSaksnummerLøsning(
            "12345",
            avsenderMottaker = AvsenderMottakerDto(
                id = null,
                idType = AvsenderMottakerDto.IdType.ORGNR,
                navn = null,
            ),
        )

        val exception = assertThrows<IllegalArgumentException> {
            avklarSakLøser.løs(kontekst, løsning)
        }

        assertThat(exception).hasMessage("AvsenderMottaker er ikke gyldig")
        verify { saksnummerRepository wasNot Called }
        verify { behandlingsflytGateway wasNot Called }
    }

    @Test
    fun `organisasjonsnummer uten id godtas når navn er oppgitt`() {
        val kontekst = opprettKontekst()
        val avsenderMottaker = AvsenderMottakerDto(
            id = null,
            idType = AvsenderMottakerDto.IdType.ORGNR,
            navn = "Organisasjon",
        )
        val løsning = AvklarSaksnummerLøsning(
            saksnummer = "12345",
            avsenderMottaker = avsenderMottaker,
        )

        justRun { saksnummerRepository.lagreSakVurdering(kontekst.kontekst.behandlingId, any()) }

        val resultat = avklarSakLøser.løs(kontekst, løsning)

        assertThat(resultat.begrunnelse).contains("Dokument er tildelt sak")
        verify(exactly = 1) {
            saksnummerRepository.lagreSakVurdering(
                kontekst.kontekst.behandlingId,
                Saksvurdering(
                    saksnummer = "12345",
                    generellSak = false,
                    opprettetNy = false,
                    journalposttittel = løsning.journalposttittel,
                    avsenderMottaker = avsenderMottaker,
                    dokumenter = løsning.dokumenter,
                ),
            )
        }
    }

    private fun opprettKontekst() =
        AvklaringsbehovKontekst(
            bruker = Bruker("ident"),
            kontekst = FlytKontekst(
                journalpostId = JournalpostId(Random.nextLong()),
                behandlingId = BehandlingId(Random.nextLong()),
                behandlingType = TypeBehandling.Journalføring
            )
        )

}
