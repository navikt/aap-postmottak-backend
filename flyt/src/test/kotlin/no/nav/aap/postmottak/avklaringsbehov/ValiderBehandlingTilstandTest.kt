package no.nav.aap.postmottak.avklaringsbehov

import no.nav.aap.komponenter.httpklient.exception.UgyldigForespørselException
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandling
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingsreferansePathParam
import no.nav.aap.postmottak.journalpostogbehandling.behandling.StegTilstand
import no.nav.aap.postmottak.journalpostogbehandling.flyt.StegStatus
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.kontrakt.steg.StegType
import org.assertj.core.api.Assertions.assertThatCode
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import java.time.LocalDateTime
import java.util.UUID

class ValiderBehandlingTilstandTest {

    @Test
    fun `løsning av avklaringsbehov som ikke hører til behandlingen gir ugyldig forespørsel`() {
        val behandling = journalføringIAvklarTema()

        assertThatThrownBy {
            ValiderBehandlingTilstand.validerTilstandBehandling(
                behandling = behandling,
                avklaringsbehov = Definisjon.AVKLAR_SAK,
                eksisterenedeAvklaringsbehov = emptyList()
            )
        }.isInstanceOf(UgyldigForespørselException::class.java)
            .hasMessage("Forsøker å løse avklaringsbehov 'AVKLAR_SAK' som ikke hører til behandlingen.")
    }

    @Test
    fun `løsning av avklaringsbehov i et senere steg enn aktivt steg gir ugyldig forespørsel`() {
        val behandling = journalføringIAvklarTema()
        val avklarSak = Avklaringsbehov(id = 1, definisjon = Definisjon.AVKLAR_SAK, funnetISteg = StegType.AVKLAR_SAK)

        assertThatThrownBy {
            ValiderBehandlingTilstand.validerTilstandBehandling(
                behandling = behandling,
                avklaringsbehov = Definisjon.AVKLAR_SAK,
                eksisterenedeAvklaringsbehov = listOf(avklarSak)
            )
        }.isInstanceOf(UgyldigForespørselException::class.java)
            .hasMessage("Aktivt steg AVKLAR_TEMA må løses før du kan løse AVKLAR_SAK.")
    }

    @Test
    fun `løsning av manuelt satt på vent er gyldig selv om ventebehovet ikke har et steg i flyten`() {
        val behandling = journalføringIAvklarTema()
        val manueltSattPåVent = Avklaringsbehov(
            id = 1,
            definisjon = Definisjon.MANUELT_SATT_PÅ_VENT,
            funnetISteg = StegType.AVKLAR_TEMA
        )

        assertThatCode {
            ValiderBehandlingTilstand.validerTilstandBehandling(
                behandling = behandling,
                avklaringsbehov = Definisjon.MANUELT_SATT_PÅ_VENT,
                eksisterenedeAvklaringsbehov = listOf(manueltSattPåVent)
            )
        }.doesNotThrowAnyException()
    }

    private fun journalføringIAvklarTema() = Behandling(
        id = BehandlingId(1),
        journalpostId = JournalpostId(1),
        stegHistorikk = listOf(StegTilstand(stegStatus = StegStatus.START, stegType = StegType.AVKLAR_TEMA)),
        opprettetTidspunkt = LocalDateTime.now(),
        referanse = BehandlingsreferansePathParam(UUID.randomUUID()),
        typeBehandling = TypeBehandling.Journalføring,
    )
}
