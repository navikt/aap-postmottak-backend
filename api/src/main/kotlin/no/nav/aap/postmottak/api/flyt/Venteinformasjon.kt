package no.nav.aap.postmottak.api.flyt

import no.nav.aap.postmottak.avklaringsbehov.løser.ÅrsakTilSettPåVent
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import java.time.LocalDate

data class Venteinformasjon(
    val definisjon: Definisjon,
    val frist: LocalDate,
    val begrunnelse: String,
    val grunn: ÅrsakTilSettPåVent,
)