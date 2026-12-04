package no.nav.aap.postmottak.avklaringsbehov.løser

import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.lookup.repository.RepositoryProvider
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovKontekst
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovRepository
import no.nav.aap.postmottak.avklaringsbehov.løsning.AvklarUnder18SamtykkeLøsning
import no.nav.aap.postmottak.gateway.Klokke
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.under18.Under18Aldersgruppe
import no.nav.aap.postmottak.under18.Under18Repository
import no.nav.aap.postmottak.under18.Under18SamtykkeVurdering
import no.nav.aap.postmottak.under18.krevAldersgrunnlag

class AvklarUnder18SamtykkeLøser(
    private val under18Repository: Under18Repository,
    private val avklaringsbehovRepository: AvklaringsbehovRepository,
    private val klokke: Klokke,
) : AvklaringsbehovsLøser<AvklarUnder18SamtykkeLøsning> {

    override fun løs(kontekst: AvklaringsbehovKontekst, løsning: AvklarUnder18SamtykkeLøsning): LøsningsResultat {
        val behandlingId = kontekst.kontekst.behandlingId
        val beggeForeldreSamtykket = løsning.beggeForeldreSamtykket

        under18Repository.lagreSamtykkevurdering(
            kontekst.kontekst.behandlingId,
            Under18SamtykkeVurdering(beggeForeldreSamtykket = beggeForeldreSamtykket)
        )

        if (!beggeForeldreSamtykket) {
            val grunnlag = under18Repository.krevAldersgrunnlag(behandlingId)
            val alderssvar = under18Repository.hentSøknadsavklaring(behandlingId)?.fylt17ÅrOg9Måneder
            if (Under18Aldersgruppe.vurder(grunnlag.fødselsdato, klokke.dagensDato(), alderssvar) == Under18Aldersgruppe.SAMTYKKE) {
                val vent = Definisjon.VENT_PA_UNDER18_SAMTYKKE
                avklaringsbehovRepository.hentAvklaringsbehovene(kontekst.kontekst.behandlingId).leggTil(
                    definisjon = vent,
                    stegType = vent.løsesISteg,
                    grunn = ÅrsakTilSettPåVent.VENTER_PÅ_OPPLYSNINGER,
                    frist = minOf(vent.utledFrist(null), grunnlag.fødselsdato.plusYears(18)),
                )
            }
        }

        return LøsningsResultat(
            if (beggeForeldreSamtykket) "Begge foreldre har samtykket" else "Samtykke mangler"
        )
    }

    override fun forBehov(): Definisjon = Definisjon.AVKLAR_UNDER18_SAMTYKKE

    companion object : LøserKonstruktør<AvklarUnder18SamtykkeLøsning> {
        override fun konstruer(
            repositoryProvider: RepositoryProvider,
            gatewayProvider: GatewayProvider
        ): AvklaringsbehovsLøser<AvklarUnder18SamtykkeLøsning> =
            AvklarUnder18SamtykkeLøser(
                repositoryProvider.provide(),
                repositoryProvider.provide(),
                gatewayProvider.provide(),
            )
    }
}
