package no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.digitalisering

import no.nav.aap.behandlingsflyt.kontrakt.hendelse.InnsendingType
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
        søknadsdato: LocalDate?,
        saksvurdering: Saksvurdering?
    ): Digitaliseringsvurdering {
        if (søknadsdato != null && kategori !in listOf(InnsendingType.SØKNAD, InnsendingType.MELDEKORT)) {
            throw UgyldigForespørselException("Dato skal kun settes for søknader eller meldekort")
        }
        if (søknadsdato == null && kategori in listOf(InnsendingType.SØKNAD, InnsendingType.MELDEKORT)) {
            throw UgyldigForespørselException("Dato må settes")
        }
        if (søknadsdato != null && søknadsdato.isAfter(journalpost.mottattDato)) {
            throw UgyldigForespørselException("Dato kan ikke være etter registrert dato. Søknadsdato: $søknadsdato. Mottatt-dato: ${journalpost.mottattDato}")
        }

        if (kategori == InnsendingType.KLAGE) {
            checkNotNull(saksvurdering) { "Saksvurdering mangler ved digitalisering av klage" }
            if (saksvurdering.opprettetNy) {
                throw UgyldigForespørselException("Klage skal knyttes mot eksisterende sak")
            }
        }

        log.info("Parser dokument med journalpostId ${journalpost.journalpostId}.")
        val dokument = DokumentTilMeldingParser.parseTilMelding(strukturertDokument, kategori)

        return Digitaliseringsvurdering(
            kategori = kategori,
            strukturertDokument = dokument?.serialiser(),
            søknadsdato = søknadsdato,
            digitalisertManueltGjennomPostmottak = true
        )
    }
}
