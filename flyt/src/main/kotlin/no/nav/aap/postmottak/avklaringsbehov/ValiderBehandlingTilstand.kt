package no.nav.aap.postmottak.avklaringsbehov

import no.nav.aap.komponenter.httpklient.exception.UgyldigForespørselException
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandling
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.kontrakt.behandling.Status
import org.slf4j.LoggerFactory

internal object ValiderBehandlingTilstand {
    private val log = LoggerFactory.getLogger(javaClass)

    fun validerTilstandBehandling(
        behandling: Behandling,
        avklaringsbehov: Definisjon?,
        eksisterenedeAvklaringsbehov: List<Avklaringsbehov>
    ) {
        validerStatus(behandling.status())
        if (avklaringsbehov != null) {
            validerVentepunkt(avklaringsbehov, eksisterenedeAvklaringsbehov)
            if (!eksisterenedeAvklaringsbehov.map { a -> a.definisjon }
                    .contains(avklaringsbehov) && !avklaringsbehov.erFrivillig()) {
                log.warn(
                    "Forsøker løse avklaringsbehov $avklaringsbehov ikke knyttet til behandlingen, " +
                        "har ${eksisterenedeAvklaringsbehov.filter { it.erÅpent() }}"
                )
                throw UgyldigForespørselException(
                    "Forsøker å løse avklaringsbehov '${avklaringsbehov.name}' som ikke hører til behandlingen."
                )
            }
            val flyt = behandling.flyt()
            if (!avklaringsbehov.erVentebehov() &&
                !flyt.erStegFørEllerLik(avklaringsbehov.løsesISteg, behandling.aktivtSteg())
            ) {
                log.warn(
                    "Forsøker løse avklaringsbehov $avklaringsbehov som er definert i et steg etter nåværende " +
                        "steg[${behandling.aktivtSteg()}] ${behandling.typeBehandling.identifikator()}"
                )
                throw UgyldigForespørselException(
                    "Aktivt steg ${behandling.aktivtSteg().name} må løses før du kan løse ${avklaringsbehov.name}."
                )
            }
        }
    }

    private fun validerVentepunkt(definisjon: Definisjon, eksisterendeAvklaringsbehov: List<Avklaringsbehov>) {
        if (definisjon.type == Definisjon.BehovType.VENTEPUNKT &&
            eksisterendeAvklaringsbehov.none { it.definisjon == definisjon && it.erÅpent() }
        ) {
            throw UgyldigForespørselException("Behandlingen er ikke lenger på vent av denne grunnen.")
        }
    }

    /**
     * Valider om behandlingen er i en tilstand hvor det er OK å skrive til den
     */
    fun validerTilstandBehandling(behandling: Behandling, versjon: Long) {
        validerStatus(behandling.status())
        if (behandling.versjon != versjon) {
            throw OutdatedBehandlingException("Behandlingen har blitt oppdatert. Versjonsnummer[$versjon] ulikt fra siste[${behandling.versjon}]")
        }
    }

    private fun validerStatus(behandlingStatus: Status) {
        if (Status.AVSLUTTET == behandlingStatus) {
            throw UgyldigForespørselException("Behandlingen er allerede avsluttet og kan ikke endres.")
        }
    }
}