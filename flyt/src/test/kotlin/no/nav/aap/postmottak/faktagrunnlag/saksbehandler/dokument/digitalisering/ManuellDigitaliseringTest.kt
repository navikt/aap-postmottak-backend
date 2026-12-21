package no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.digitalisering

import no.nav.aap.behandlingsflyt.kontrakt.hendelse.InnsendingType
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.ArbeidIPeriodeV0
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.MeldekortV0
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.SøknadV0
import no.nav.aap.komponenter.httpklient.exception.UgyldigForespørselException
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.gateway.serialiser
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import org.junit.jupiter.params.provider.EnumSource
import java.time.LocalDate

class ManuellDigitaliseringTest {
    private val mottattDato = LocalDate.of(2026, 1, 2)
    private val søknad = SøknadV0(student = null, yrkesskade = "Nei", oppgitteBarn = null)
    private val eksisterendeSak = Saksvurdering(saksnummer = "123", opprettetNy = false)
    private val nyopprettetSak = Saksvurdering(saksnummer = "123", opprettetNy = true)

    // Uke 2 og 3 i 2026: 5.-11. og 12.-18. januar
    private val meldekort = MeldekortV0(
        harDuArbeidet = false,
        timerArbeidPerPeriode = listOf(LocalDate.of(2026, 1, 5), LocalDate.of(2026, 1, 12)).flatMap { mandag ->
            (0L..6L).map { ArbeidIPeriodeV0(mandag.plusDays(it), mandag.plusDays(it), 0.0) }
        }
    )

    @Test
    fun `validerer og digitaliserer søknad mot den valgte journalposten`() {
        val journalpost = TestJournalposter.papirsøknad().tilJournalpost(mottattDato = mottattDato)
        val tidligereJournalpost = TestJournalposter.papirsøknad()
            .tilJournalpost(mottattDato = mottattDato.minusDays(1))

        val vurdering = ManuellDigitalisering.lagVurdering(
            journalpost = journalpost,
            kategori = InnsendingType.SØKNAD,
            strukturertDokument = søknad.serialiser(),
            innsendtDato = mottattDato,
            saksvurdering = eksisterendeSak
        )

        assertThat(vurdering).isEqualTo(
            Digitaliseringsvurdering(InnsendingType.SØKNAD, søknad.serialiser(), mottattDato, true)
        )
        val feil = assertThrows<UgyldigForespørselException> {
            ManuellDigitalisering.lagVurdering(
                journalpost = tidligereJournalpost,
                kategori = InnsendingType.SØKNAD,
                strukturertDokument = søknad.serialiser(),
                innsendtDato = mottattDato,
                saksvurdering = eksisterendeSak
            )
        }
        assertThat(feil).hasMessageContaining("Søknadsdato kan ikke være etter registrert dato")
    }

    @ParameterizedTest
    @CsvSource(
        "SØKNAD, null",
        "MELDEKORT, null",
        nullValues = ["null"]
    )
    fun `krever dato for søknader og meldekort`(kategori: InnsendingType, innsendtDato: LocalDate?) {
        val journalpost = TestJournalposter.leggTil().tilJournalpost(mottattDato = mottattDato)

        val feil = assertThrows<UgyldigForespørselException> {
            ManuellDigitalisering.lagVurdering(
                journalpost = journalpost,
                kategori = kategori,
                strukturertDokument = null,
                innsendtDato = innsendtDato,
                saksvurdering = eksisterendeSak
            )
        }

        assertThat(feil).hasMessage("Dato må settes")
    }

    @ParameterizedTest
    @CsvSource(
        "KLAGE, 2026-01-02",
        "LEGEERKLÆRING, 2026-01-02",
    )
    fun `skal kun sette dato for søknader og meldekort`(kategori: InnsendingType, innsendtDato: LocalDate) {
        val journalpost = TestJournalposter.leggTil().tilJournalpost(mottattDato = mottattDato)

        val feil = assertThrows<UgyldigForespørselException> {
            ManuellDigitalisering.lagVurdering(
                journalpost = journalpost,
                kategori = kategori,
                strukturertDokument = null,
                innsendtDato = innsendtDato,
                saksvurdering = eksisterendeSak
            )
        }

        assertThat(feil).hasMessage("Dato skal kun settes for søknader eller meldekort")
    }

    @Test
    fun `avviser meldekort med dato før siste dag i meldeperioden`() {
        val journalpost = TestJournalposter.leggTil().tilJournalpost(mottattDato = LocalDate.of(2026, 3, 1))

        val feil = assertThrows<UgyldigForespørselException> {
            ManuellDigitalisering.lagVurdering(
                journalpost = journalpost,
                kategori = InnsendingType.MELDEKORT,
                strukturertDokument = meldekort.serialiser(),
                innsendtDato = LocalDate.of(2026, 1, 17),
                saksvurdering = eksisterendeSak
            )
        }

        assertThat(feil).hasMessageContaining("Dato kan ikke være før siste dag i valgt meldeperiode")
    }

    @ParameterizedTest
    @CsvSource("2026-01-18", "2026-01-19", "2026-02-01")
    fun `godtar meldekort med dato fra og med siste dag i meldeperioden`(dato: LocalDate) {
        val journalpost = TestJournalposter.leggTil().tilJournalpost(mottattDato = LocalDate.of(2026, 3, 1))

        val vurdering = ManuellDigitalisering.lagVurdering(
            journalpost = journalpost,
            kategori = InnsendingType.MELDEKORT,
            strukturertDokument = meldekort.serialiser(),
            innsendtDato = dato,
            saksvurdering = eksisterendeSak
        )

        assertThat(vurdering.søknadsdato).isEqualTo(dato)
    }

    @Test
    fun `meldekort uten strukturert dokument valideres ikke mot meldeperiode`() {
        val journalpost = TestJournalposter.leggTil().tilJournalpost(mottattDato = mottattDato)

        val vurdering = ManuellDigitalisering.lagVurdering(
            journalpost = journalpost,
            kategori = InnsendingType.MELDEKORT,
            strukturertDokument = null,
            innsendtDato = mottattDato,
            saksvurdering = eksisterendeSak
        )

        assertThat(vurdering).isEqualTo(
            Digitaliseringsvurdering(InnsendingType.MELDEKORT, null, mottattDato, true)
        )
    }

    @Test
    fun `godtar søknad på nyopprettet sak`() {
        val journalpost = TestJournalposter.papirsøknad().tilJournalpost(mottattDato = mottattDato)

        val vurdering = ManuellDigitalisering.lagVurdering(
            journalpost = journalpost,
            kategori = InnsendingType.SØKNAD,
            strukturertDokument = søknad.serialiser(),
            innsendtDato = mottattDato,
            saksvurdering = nyopprettetSak
        )

        assertThat(vurdering.kategori).isEqualTo(InnsendingType.SØKNAD)
    }

    @ParameterizedTest
    @EnumSource(InnsendingType::class, names = ["SØKNAD"], mode = EnumSource.Mode.EXCLUDE)
    fun `avviser alle andre kategorier enn søknad på nyopprettet sak`(kategori: InnsendingType) {
        val journalpost = TestJournalposter.leggTil().tilJournalpost(mottattDato = mottattDato)

        val feil = assertThrows<UgyldigForespørselException> {
            ManuellDigitalisering.lagVurdering(
                journalpost = journalpost,
                kategori = kategori,
                strukturertDokument = null,
                innsendtDato = null,
                saksvurdering = nyopprettetSak
            )
        }

        assertThat(feil).hasMessage("Kun søknad kan opprette ny sak")
    }

    @Test
    fun `avviser meldekort på nyopprettet sak selv om dokument og dato er gyldig`() {
        val journalpost = TestJournalposter.leggTil().tilJournalpost(mottattDato = LocalDate.of(2026, 3, 1))

        val feil = assertThrows<UgyldigForespørselException> {
            ManuellDigitalisering.lagVurdering(
                journalpost = journalpost,
                kategori = InnsendingType.MELDEKORT,
                strukturertDokument = meldekort.serialiser(),
                innsendtDato = LocalDate.of(2026, 1, 19),
                saksvurdering = nyopprettetSak
            )
        }

        assertThat(feil).hasMessage("Kun søknad kan opprette ny sak")
    }

    @Test
    fun `godtar annen kategori enn søknad på eksisterende sak`() {
        val journalpost = TestJournalposter.leggTil().tilJournalpost(mottattDato = mottattDato)

        val vurdering = ManuellDigitalisering.lagVurdering(
            journalpost = journalpost,
            kategori = InnsendingType.LEGEERKLÆRING,
            strukturertDokument = null,
            innsendtDato = null,
            saksvurdering = eksisterendeSak
        )

        assertThat(vurdering.kategori).isEqualTo(InnsendingType.LEGEERKLÆRING)
    }

    @Test
    fun `krever avklart sak`() {
        val journalpost = TestJournalposter.leggTil().tilJournalpost()

        val feil = assertThrows<IllegalStateException> {
            ManuellDigitalisering.lagVurdering(
                journalpost = journalpost,
                kategori = InnsendingType.KLAGE,
                strukturertDokument = null,
                innsendtDato = null,
                saksvurdering = null
            )
        }

        assertThat(feil).hasMessage("Saksvurdering mangler ved digitalisering")
    }
}
