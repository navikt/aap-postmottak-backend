package no.nav.aap.postmottak.forretningsflyt.steg.dokumentflyt

import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.InnsendingType
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.JaNeiVetIkke
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.KlageV0
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.LegeerklæringV0
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.OppgitteBarn
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.StudentStatus
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.SøknadStudentDto
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.SøknadUtenlandsoppholdV0
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.SøknadV0
import no.nav.aap.behandlingsflyt.kontrakt.statistikk.ResultatKode
import no.nav.aap.komponenter.json.DefaultJsonMapper
import no.nav.aap.komponenter.type.Periode
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.digitalisering.Digitaliseringsvurdering
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.digitalisering.DigitaliseringsvurderingRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.overlever.DokumentOverleveringService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.overlever.OverleveringVurdering
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.overlever.OverleveringVurderingRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksinfo
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.flyt.steg.FantAvklaringsbehov
import no.nav.aap.postmottak.flyt.steg.Fortsett
import no.nav.aap.postmottak.flyt.steg.Fullført
import no.nav.aap.postmottak.flyt.steg.FunnetAvklaringsbehov
import no.nav.aap.postmottak.gateway.BehandlingsflytGateway
import no.nav.aap.postmottak.gateway.DokumentTilMeldingParser
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandling
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.journalpostogbehandling.behandling.dokumenter.KanalFraKodeverk
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.unleash.UnleashGateway
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDate
import java.time.LocalDateTime


class OverleverTilFagsystemStegTest {

    val struktureringsvurderingRepository: DigitaliseringsvurderingRepository = mockk(relaxed = true)
    val behandlingsflytKlient: BehandlingsflytGateway = mockk(relaxed = true)
    val journalpostRepository: JournalpostRepository = mockk()
    val saksnummerRepository: SaksnummerRepository = mockk()
    val overleveringVurderingRepository: OverleveringVurderingRepository = mockk()
    val unleashGateway: UnleashGateway = mockk(relaxed = true)
    val avklaringsbehovRepository: AvklaringsbehovRepository = mockk(relaxed = true)

    val overførTilFagsystemSteg = OverleverTilFagsystemSteg(
        struktureringsvurderingRepository,
        behandlingsflytKlient,
        journalpostRepository,
        saksnummerRepository,
        overleveringVurderingRepository,
        avklaringsbehovRepository,
    )

    val kontekst: FlytKontekst = mockk(relaxed = true)
    val journalpostId: JournalpostId = JournalpostId(123)
    val behandling: Behandling = mockk()
    val saksnummer = "String"
    val kanal = KanalFraKodeverk.NAV_NO
    val mottattDato: LocalDate = LocalDate.of(
        2021,
        1,
        1
    )

    @BeforeEach
    fun beforeEach() {
        every { journalpostRepository.hentHvisEksisterer(any<BehandlingId>()) } returns
                TestJournalposter.leggTil { journalpostId = 123 }.tilJournalpost()
        every { saksnummerRepository.hentSakVurdering(any())?.saksnummer } returns saksnummer
        every { saksnummerRepository.hentKelvinSaker(any()) } returns emptyList()
    }

    @AfterEach
    fun afterEach() {
        clearAllMocks()
    }


    @Test
    fun `hvis søknad er manuelt strukturert, blir strukturert dokument sendt til behandlingsflyt`() {
        val kontekst: FlytKontekst = mockk(relaxed = true)
        val søknad = SøknadV0(
            student = SøknadStudentDto(
                erStudent = StudentStatus.Nei,
                kommeTilbake = JaNeiVetIkke.Nei
            ),
            yrkesskade = "Nei",
            oppgitteBarn = null
        )
        val struktureringsvurdering = Digitaliseringsvurdering(
            kategori = InnsendingType.SØKNAD,
            strukturertDokument = DefaultJsonMapper.toJson(søknad),
            søknadsdato = mottattDato,
            digitalisertManueltGjennomPostmottak = null
        )

        val journalpost = TestJournalposter.leggTil {
            journalpostId = 123
            digitalSøknad()
        }.tilJournalpost()

        every { journalpostRepository.hentHvisEksisterer(any<BehandlingId>()) } returns journalpost
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns null
        every { overleveringVurderingRepository.lagre(any(), any()) } returns Unit
        every { struktureringsvurderingRepository.hentHvisEksisterer(any()) } returns struktureringsvurdering

        overførTilFagsystemSteg.utfør(kontekst)

        verify(exactly = 1) {
            behandlingsflytKlient.sendHendelse(
                journalpostId,
                kanal,
                mottattDato.atStartOfDay(),
                InnsendingType.SØKNAD,
                saksnummer,
                DokumentTilMeldingParser
                    .parseTilMelding(struktureringsvurdering.strukturertDokument, InnsendingType.SØKNAD),
                false
            )
        }
    }

    @Test
    fun `begrunnelse fra overleveringsvurdering brukes når klage mangler beskrivelse`() {
        val klage = KlageV0(
            kravMottatt = mottattDato,
            beskrivelse = "",
            behandlingReferanse = "referanse",
            skalOppretteNyBehandling = false,
        )
        val struktureringsvurdering = Digitaliseringsvurdering(
            kategori = InnsendingType.KLAGE,
            strukturertDokument = DefaultJsonMapper.toJson(klage),
            søknadsdato = mottattDato,
            digitalisertManueltGjennomPostmottak = null,
        )

        every { struktureringsvurderingRepository.hentHvisEksisterer(any()) } returns struktureringsvurdering
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns OverleveringVurdering(
            skalOverleveresTilKelvin = true,
            begrunnelse = "MIN BEGRUNNELSE"
        )

        overførTilFagsystemSteg.utfør(kontekst)

        verify(exactly = 1) {
            behandlingsflytKlient.sendHendelse(
                journalpostId,
                kanal,
                mottattDato.atStartOfDay(),
                InnsendingType.KLAGE,
                saksnummer,
                klage.copy(beskrivelse = "MIN BEGRUNNELSE"),
                false
            )
        }
    }

    @Test
    fun `legeerklæring med avslag på alle kelvin-saker gir avklaringsbehov om overlevering`() {
        val kontekst: FlytKontekst = mockk(relaxed = true)
        val struktureringsvurdering = Digitaliseringsvurdering(
            InnsendingType.LEGEERKLÆRING, null, mottattDato, null
        )

        val journalpost = TestJournalposter.leggTil { journalpostId = 123 }.tilJournalpost()
        every { journalpostRepository.hentHvisEksisterer(any<BehandlingId>()) } returns journalpost
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns null
        every { struktureringsvurderingRepository.hentHvisEksisterer(any()) } returns struktureringsvurdering

        every { saksnummerRepository.hentKelvinSaker(any()) } returns listOf(
            Saksinfo(
                saksnummer = "...",
                periode = Periode(LocalDate.now(), LocalDate.now()),
                avslag = true,
                resultat = ResultatKode.AVSLAG,
                finnesÅpenBehandling = false,
                harRettNåEllerIFramtiden = false
            )
        )

        val resultat = overførTilFagsystemSteg.utfør(kontekst)

        verify(exactly = 0) { overleveringVurderingRepository.lagre(any(), any()) }
        verify(exactly = 0) { behandlingsflytKlient.sendHendelse(any(), any(), any(), any(), any(), any(), any()) }
        assertEquals(FunnetAvklaringsbehov::class.simpleName, resultat.transisjon()::class.simpleName)

        // Etter at løsning er sendt inn:
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns OverleveringVurdering(
            skalOverleveresTilKelvin = true,
            begrunnelse = "MIN BEGRUNNELSE",
        )

        val resultat2 = overførTilFagsystemSteg.utfør(kontekst)
        verify(exactly = 0) { overleveringVurderingRepository.lagre(any(), any()) }
        verify(exactly = 1) {
            behandlingsflytKlient.sendHendelse(
                any(),
                any(),
                any(),
                any(),
                any(),
                LegeerklæringV0(beskrivelse = "MIN BEGRUNNELSE"),
                any()
            )
        }
        assertEquals(Fortsett::class.simpleName, resultat2.transisjon()::class.simpleName)
    }

    @Test
    fun `hvis automatisk journalføring blir digital søknad fra joark sendt til behandlingsflyt`() {
        val journalpostJson = DefaultJsonMapper.toJson(
            SøknadV0(
                student = SøknadStudentDto(erStudent = StudentStatus.Nei, kommeTilbake = JaNeiVetIkke.Nei),
                yrkesskade = "Nei",
                oppgitteBarn = OppgitteBarn(emptySet()),
            )
        )

        every { struktureringsvurderingRepository.hentHvisEksisterer(any()) } returns Digitaliseringsvurdering(
            InnsendingType.SØKNAD, journalpostJson, mottattDato, null
        )
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns null
        every { overleveringVurderingRepository.lagre(any(), any()) } returns Unit

        overførTilFagsystemSteg.utfør(kontekst)

        verify(exactly = 1) {
            behandlingsflytKlient.sendHendelse(
                journalpostId,
                kanal,
                mottattDato.atStartOfDay(),
                InnsendingType.SØKNAD,
                saksnummer,
                DokumentTilMeldingParser
                    .parseTilMelding(journalpostJson, InnsendingType.SØKNAD),
                false
            )
        }
    }

    @Test
    fun `hvis journalposten er dialogmelding kreves manuell avklaring`() {
        every { struktureringsvurderingRepository.hentHvisEksisterer(any())?.kategori } returns InnsendingType.DIALOGMELDING
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns null

        val stegresultat = overførTilFagsystemSteg.utfør(kontekst)
        assertEquals(stegresultat::class.simpleName, FantAvklaringsbehov::class.simpleName)
        val funnetAvklaringsbehov = stegresultat.transisjon() as FunnetAvklaringsbehov
        assertThat(funnetAvklaringsbehov.avklaringsbehov()).isEqualTo(Definisjon.AVKLAR_OVERLEVERING)
    }

    @Test
    fun `dialogmelding som skal til behandlingsflyt blir sendt korrekt`() {
        every { struktureringsvurderingRepository.hentHvisEksisterer(any()) } returns Digitaliseringsvurdering(
            InnsendingType.DIALOGMELDING,
            null,
            null,
            null
        )
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns OverleveringVurdering(
            true,
            begrunnelse = null
        )
        val journalpost = TestJournalposter.leggTil { journalpostId = 123 }
            .tilJournalpost(mottattDato = mottattDato, mottattTid = mottattDato.atStartOfDay())
        every { journalpostRepository.hentHvisEksisterer(any<BehandlingId>()) } returns journalpost

        val stegresultat = overførTilFagsystemSteg.utfør(kontekst)
        verify(exactly = 1) {
            behandlingsflytKlient.sendHendelse(
                journalpostId,
                kanal,
                mottattDato.atStartOfDay(),
                InnsendingType.DIALOGMELDING,
                saksnummer,
                null,
                false
            )
        }
        assertThat(stegresultat).isEqualTo(Fullført)
    }

    @Test
    fun `hvis meldekort ikke inneholder strukturert dokument blir det ikke overført til fagsystem`() {
        val kontekst: FlytKontekst = mockk(relaxed = true)
        val digitaliseringsvurdering = Digitaliseringsvurdering(
            InnsendingType.MELDEKORT, null, mottattDato, true
        )
        every { struktureringsvurderingRepository.hentHvisEksisterer(any()) } returns digitaliseringsvurdering
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns null
        every { overleveringVurderingRepository.lagre(any(), any()) } returns Unit

        val stegresultat = overførTilFagsystemSteg.utfør(kontekst)

        verify(exactly = 1) {
            overleveringVurderingRepository.lagre(any(), OverleveringVurdering(false, begrunnelse = null))
        }
        verify(exactly = 0) {
            behandlingsflytKlient.sendHendelse(any(), any(), any(), any(), any(), any(), any())
        }
        assertThat(stegresultat).isEqualTo(Fullført)
    }

    @ParameterizedTest
    @CsvSource(
        "2020-12-31, 2021-01-01T10:15, true, 2020-12-31T00:00, true",
        "null, 2021-01-01T10:15, false, 2021-01-01T10:15, false",
        "null, null, null, 2021-01-01T00:00, false",
        nullValues = ["null"]
    )
    fun `beholder prioritering av mottatt-tidspunkt og digitaliseringsmarkør`(
        søknadsdato: LocalDate?,
        mottattTid: LocalDateTime?,
        digitalisertManuelt: Boolean?,
        forventetMottattTid: LocalDateTime,
        forventetDigitalisertManuelt: Boolean
    ) {
        val søknad = SøknadV0(student = null, yrkesskade = "Nei", oppgitteBarn = null)
        val journalpost = TestJournalposter.papirsøknad().tilJournalpost(
            mottattDato = mottattDato,
            mottattTid = mottattTid
        )
        val vurdering = Digitaliseringsvurdering(
            InnsendingType.SØKNAD, DefaultJsonMapper.toJson(søknad), søknadsdato, digitalisertManuelt
        )
        every { journalpostRepository.hentHvisEksisterer(any<BehandlingId>()) } returns journalpost
        every { struktureringsvurderingRepository.hentHvisEksisterer(any()) } returns vurdering
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns OverleveringVurdering(true, null)

        overførTilFagsystemSteg.utfør(kontekst)

        verify(exactly = 1) {
            behandlingsflytKlient.sendHendelse(
                journalpost.journalpostId,
                journalpost.kanal,
                forventetMottattTid,
                InnsendingType.SØKNAD,
                saksnummer,
                søknad,
                forventetDigitalisertManuelt
            )
        }
    }

    @Test
    fun `kan overlevere med annen journalpost-ID og kildejournalpostens mottaksopplysninger`() {
        val søknad = SøknadV0(student = null, yrkesskade = "Nei", oppgitteBarn = null)
        val kildejournalpost = TestJournalposter.papirsøknad().tilJournalpost(
            mottattDato = mottattDato,
            mottattTid = mottattDato.atTime(10, 15)
        )
        val nyJournalpostId = JournalpostId(kildejournalpost.journalpostId.referanse + 1)
        val vurdering = Digitaliseringsvurdering(
            InnsendingType.SØKNAD, DefaultJsonMapper.toJson(søknad), null, true
        )

        DokumentOverleveringService(behandlingsflytKlient).overlever(
            journalpostId = nyJournalpostId,
            kildejournalpost = kildejournalpost,
            digitaliseringsvurdering = vurdering,
            saksnummer = saksnummer,
            begrunnelse = null
        )

        verify(exactly = 1) {
            behandlingsflytKlient.sendHendelse(
                nyJournalpostId,
                kildejournalpost.kanal,
                mottattDato.atTime(10, 15),
                InnsendingType.SØKNAD,
                saksnummer,
                søknad,
                true
            )
        }
    }

    @Test
    fun `søknad om AAP i utlandet overleveres automatisk til behandlingsflyt med melding`() {
        val melding = SøknadUtenlandsoppholdV0(mottattDato = mottattDato)
        val digitaliseringsvurdering = Digitaliseringsvurdering(
            kategori = InnsendingType.SØKNAD_UTENLANDSOPPHOLD,
            strukturertDokument = DefaultJsonMapper.toJson(melding),
            søknadsdato = null,
            digitalisertManueltGjennomPostmottak = false,
        )
        val journalpost = TestJournalposter.leggTil {
            journalpostId = 123
            brevkode = Brevkoder.SØKNAD_OM_AAP_I_UTLANDET
        }.tilJournalpost()
        every { journalpostRepository.hentHvisEksisterer(any<BehandlingId>()) } returns journalpost
        every { overleveringVurderingRepository.hentHvisEksisterer(any()) } returns null
        every { overleveringVurderingRepository.lagre(any(), any()) } returns Unit
        every { struktureringsvurderingRepository.hentHvisEksisterer(any()) } returns digitaliseringsvurdering

        val resultat = overførTilFagsystemSteg.utfør(kontekst)

        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
        verify(exactly = 1) {
            overleveringVurderingRepository.lagre(any(), OverleveringVurdering(true, null))
        }
        verify(exactly = 1) {
            behandlingsflytKlient.sendHendelse(
                journalpost.journalpostId,
                journalpost.kanal,
                any(),
                InnsendingType.SØKNAD_UTENLANDSOPPHOLD,
                saksnummer,
                melding,
                false
            )
        }
    }
}
