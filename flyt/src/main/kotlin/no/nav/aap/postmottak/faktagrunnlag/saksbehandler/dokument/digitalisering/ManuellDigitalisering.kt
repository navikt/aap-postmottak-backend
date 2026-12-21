package no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.digitalisering

import no.nav.aap.behandlingsflyt.kontrakt.hendelse.InnsendingType
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.MeldekortV0
import no.nav.aap.komponenter.httpklient.exception.UgyldigForespørselException
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.gateway.DokumentTilMeldingParser
import no.nav.aap.postmottak.gateway.serialiser
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Journalpost
import org.slf4j.LoggerFactory
import java.time.LocalDate

object ManuellDigitalisering {
    private val log = LoggerFactory.getLogger(ManuellDigitalisering::class.java)

    fun lagVurdering(
        journalpost: Journalpost,
        kategori: InnsendingType,
        strukturertDokument: String?,
        innsendtDato: LocalDate?,
        saksvurdering: Saksvurdering?
    ): Digitaliseringsvurdering {
        checkNotNull(saksvurdering) { "Saksvurdering mangler ved digitalisering" }
        if (saksvurdering.opprettetNy && kategori != InnsendingType.SØKNAD) {
            throw UgyldigForespørselException("Kun søknad kan opprette ny sak")
        }

        when (kategori) {
            InnsendingType.SØKNAD -> validerSøknadsdato(innsendtDato, journalpost)
            InnsendingType.MELDEKORT -> validerMeldedato(innsendtDato, strukturertDokument, kategori)
            else -> {
                if (innsendtDato != null) {
                    throw UgyldigForespørselException("Dato skal kun settes for søknader eller meldekort")
                }
            }
        }

        log.info("Parser dokument med journalpostId ${journalpost.journalpostId}.")
        val dokument = DokumentTilMeldingParser.parseTilMelding(strukturertDokument, kategori)

        return Digitaliseringsvurdering(
            kategori = kategori,
            strukturertDokument = dokument?.serialiser(),
            søknadsdato = innsendtDato,
            digitalisertManueltGjennomPostmottak = true
        )
    }

    private fun validerSøknadsdato(
        innsendtDato: LocalDate?,
        journalpost: Journalpost
    ) {
        if (innsendtDato == null) {
            throw UgyldigForespørselException("Dato må settes")
        }
        if (innsendtDato.isAfter(journalpost.mottattDato)) {
            throw UgyldigForespørselException("Søknadsdato kan ikke være etter registrert dato. Søknadsdato: $innsendtDato. Mottatt-dato: ${journalpost.mottattDato}")
        }
    }

    private fun validerMeldedato(
        innsendtDato: LocalDate?,
        strukturertDokument: String?,
        kategori: InnsendingType
    ) {
        if (innsendtDato == null) {
            throw UgyldigForespørselException("Dato må settes")
        }

        if (strukturertDokument != null) {
            // TODO: Vi bør validere denne datoen også når strukturertDokument er null, men frontend sender ikke med nok data
            
            val dokument = DokumentTilMeldingParser.parseTilMelding(strukturertDokument, kategori)
            if (dokument !is MeldekortV0) {
                throw IllegalStateException("Klarte ikke parse meldekort")
            }

            val sisteDagIMeldeperioden = dokument.timerArbeidPerPeriode.maxOfOrNull { it.tilOgMedDato }
            if (sisteDagIMeldeperioden != null && innsendtDato.isBefore(sisteDagIMeldeperioden)) {
                throw UgyldigForespørselException(
                    "Dato kan ikke være før siste dag i valgt meldeperiode. " +
                            "Dato: $innsendtDato. Siste dag i meldeperioden: $sisteDagIMeldeperioden"
                )
            }
        }
    }
}
