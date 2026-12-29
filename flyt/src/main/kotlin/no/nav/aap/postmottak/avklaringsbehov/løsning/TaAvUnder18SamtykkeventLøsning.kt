package no.nav.aap.postmottak.avklaringsbehov.løsning

import com.fasterxml.jackson.annotation.JsonProperty
import com.fasterxml.jackson.annotation.JsonTypeName
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.lookup.repository.RepositoryProvider
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovKontekst
import no.nav.aap.postmottak.avklaringsbehov.løser.LøsningsResultat
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.VENT_PA_UNDER18_SAMTYKKE_KODE

@JsonTypeName(VENT_PA_UNDER18_SAMTYKKE_KODE)
class TaAvUnder18SamtykkeventLøsning(
    @param:JsonProperty("behovstype", required = true, defaultValue = VENT_PA_UNDER18_SAMTYKKE_KODE)
    val behovstype: String = VENT_PA_UNDER18_SAMTYKKE_KODE
) : AvklaringsbehovLøsning {
    override fun løs(
        repositoryProvider: RepositoryProvider,
        gatewayProvider: GatewayProvider,
        kontekst: AvklaringsbehovKontekst
    ): LøsningsResultat = LøsningsResultat("Tatt av vent")
}
