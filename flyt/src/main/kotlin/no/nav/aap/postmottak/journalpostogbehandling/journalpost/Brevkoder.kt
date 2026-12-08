package no.nav.aap.postmottak.journalpostogbehandling.journalpost

import no.nav.aap.behandlingsflyt.kontrakt.hendelse.InnsendingType

/**
 * NB: Behandlingstypene er hentet fra felles kodeverk - og må oppdateres dersom kodeverket endres.
 * Behandlingstypene for Norg er hentet fra TemaSkjemaRuting.
 * behandlingstypeGosys angir typer som Oppgave tillater uten behandlingstema.
 * TemaSkjemaGjelder kan også være aktuelt for å hente behandlingstema og behandlingstype
 * TODO: Kan vurdere å integrere mot felleskodeverk
 */
enum class Brevkoder(
    val kode: String,
    val behandlingstype: String?,
    val behandlingstypeGosys: String? = null
) {
    SØKNAD("NAV 11-13.05", null, Behandlingstype.SØKNAD.kode),
    STANDARD_ETTERSENDING("NAVe 11-13.05", null),
    SØKNAD_OM_AAP_I_UTLANDET("NAV 11-03.07", null),
    LEGEERKLÆRING("NAV 08-07.08", null),
    SØKNAD_OM_REISESTØNAD("NAV 11-12.05", null),
    SØKNAD_OM_REISESTØNAD_ETTERSENDELSE("NAVe 11-12.05", null),
    ANKE("NAV 90-00.08 A", Behandlingstype.KLAGE.kode, Behandlingstype.KLAGE.kode),
    KLAGE("NAV 90-00.08 K", Behandlingstype.KLAGE.kode, Behandlingstype.KLAGE.kode),
    KLAGE_ANKE("NAV 90-00.08", Behandlingstype.KLAGE.kode, Behandlingstype.KLAGE.kode),
    ANKE_ETTERSENDELSE("NAVe 90-00.08 A", null),
    KLAGE_ETTERSENDELSE("NAVe 90-00.08 K", null),
    BREV_UTLAND("UTL", Behandlingstype.UTLAND.kode, Behandlingstype.UTLAND.kode),
    EGENERKLÆRING_AAP_EØS("NAV 11-03.08", Behandlingstype.EU_EØS_PRAKSISENDRING.kode),
    MELDEKORT("NAV 00-10.02", null),
    MELDEKORT_KORRIGERING("NAV 00-10.03", null),
    ANNEN("ANNEN", null);

    companion object {
        fun fraKode(kode: String) = entries.find { it.kode == kode } ?: ANNEN
    }
}

enum class Behandlingstema(val kode: String) {
    AAP("ab0014");
}

enum class Behandlingstype(val kode: String) {
    SØKNAD("ae0034"),
    KLAGE("ae0058"),
    EU_EØS_PRAKSISENDRING("ae0237"),
    UTLAND("ae0106");
}

object BrevkoderHelper {
    fun finnBehandlingstema(behandlingstema: String?): String =
        behandlingstema ?: Behandlingstema.AAP.kode

    fun finnBehandlingstype(brevkode: String?): String? =
        brevkode?.let { Brevkoder.fraKode(it).behandlingstype }

    fun finnBehandlingstypeForGosys(brevkode: String?): String? =
        brevkode?.let { Brevkoder.fraKode(it).behandlingstypeGosys }

    /**
     * Forsøker å mappe brevkode til innsendingstype. Null betyr at
     * man ikke har funnet noen passende innsendingtype.
     */
    fun mapTilInnsendingType(brevkode: String): InnsendingType? {
        val brevkodeTilInnsendingMap = mapOf(
            Brevkoder.SØKNAD to InnsendingType.SØKNAD,
            Brevkoder.LEGEERKLÆRING to InnsendingType.LEGEERKLÆRING,
            Brevkoder.MELDEKORT to InnsendingType.MELDEKORT,
            Brevkoder.MELDEKORT_KORRIGERING to InnsendingType.MELDEKORT,
            Brevkoder.KLAGE to InnsendingType.KLAGE,
            Brevkoder.SØKNAD_OM_AAP_I_UTLANDET to InnsendingType.SØKNAD_UTENLANDSOPPHOLD
        )

        return brevkodeTilInnsendingMap[Brevkoder.fraKode(brevkode)]
    }

}