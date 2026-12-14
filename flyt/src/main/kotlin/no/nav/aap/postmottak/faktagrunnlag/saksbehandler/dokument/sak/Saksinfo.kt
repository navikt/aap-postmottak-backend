package no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak

import no.nav.aap.behandlingsflyt.kontrakt.statistikk.ResultatKode
import no.nav.aap.komponenter.type.Periode

data class Saksinfo(
    val saksnummer: String,
    val periode: Periode,
    val avslag: Boolean = false,
    val resultat: ResultatKode? = null,
    val finnesÅpenBehandling: Boolean? = null,
    val harRettNåEllerIFramtiden: Boolean?,
)

fun List<Saksinfo>.sistePerSaksnummer(): List<Saksinfo> = associateBy { it.saksnummer }.values.toList()

/**
 * Legeerklæringer skal ikke trigge automatisk revurdering dersom alle tidligere AAP-saker er avslag,
 * med mindre det finnes en åpen behandling eller minst én sak ikke er avslag.
 */
fun List<Saksinfo>.tillaterAutomatiskBehandlingAvLegeerklæring(): Boolean {
    val harÅpenBehandling = any { it.finnesÅpenBehandling == true }
    val harRettNåEllerIFramtiden = any { it.harRettNåEllerIFramtiden == true }
    return isEmpty() || harÅpenBehandling || harRettNåEllerIFramtiden
}

