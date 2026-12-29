package no.nav.aap.postmottak.forretningsflyt.steg.journalføring

import io.mockk.clearAllMocks
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import no.nav.aap.behandlingsflyt.kontrakt.statistikk.ResultatKode
import no.nav.aap.komponenter.type.Periode
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovRepository
import no.nav.aap.postmottak.avklaringsbehov.løser.BehandlingsflytGatewayMock
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostService
import no.nav.aap.postmottak.faktagrunnlag.register.PersonService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksinfo
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.AvklarTemaRepository
import no.nav.aap.postmottak.journalpostogbehandling.behandling.dokumenter.KanalFraKodeverk
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.Tema
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.TemaVurdering
import no.nav.aap.postmottak.flyt.steg.FantAvklaringsbehov
import no.nav.aap.postmottak.flyt.steg.Fullført
import no.nav.aap.postmottak.flyt.steg.FunnetAvklaringsbehov
import no.nav.aap.postmottak.flyt.steg.StegResultat
import no.nav.aap.postmottak.gateway.AvsenderMottakerDto
import no.nav.aap.postmottak.gateway.BehandlingsflytSak
import no.nav.aap.postmottak.gateway.Fagsystem
import no.nav.aap.postmottak.gateway.ForelderPersonopplysninger
import no.nav.aap.postmottak.gateway.Foreldreansvar
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.gateway.JournalpostGateway
import no.nav.aap.postmottak.gateway.Klokke
import no.nav.aap.postmottak.gateway.PersondataGateway
import no.nav.aap.postmottak.gateway.SafJournalpost
import no.nav.aap.postmottak.gateway.SafSak
import no.nav.aap.postmottak.gateway.SafTilknyttetJournalpost
import no.nav.aap.postmottak.gateway.Navn
import no.nav.aap.postmottak.gateway.NavnMedIdent
import no.nav.aap.postmottak.gateway.GeografiskTilknytning
import no.nav.aap.postmottak.gateway.GeografiskTilknytningOgAdressebeskyttelse
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.DokumentInfoId
import no.nav.aap.postmottak.klient.behandlingsflyt.BehandlingsflytKlient
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.kontrakt.steg.StegType
import no.nav.aap.postmottak.test.FakeUnleash
import no.nav.aap.postmottak.test.fakes.InMemoryAvklaringsbehovRepository
import no.nav.aap.postmottak.test.fakes.InMemoryUnder18Repository
import no.nav.aap.postmottak.test.fakes.TestJournalPost
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryAvklarTemaRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemorySaksnummerRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryBehandlingRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryFlytJobbRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryJournalpostRepository
import no.nav.aap.postmottak.test.inmemoryrepo.InMemoryPersonRepository
import no.nav.aap.postmottak.under18.Under18Journalføring
import no.nav.aap.unleash.PostmottakFeature
import no.nav.aap.unleash.UnleashGateway
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.EnumSource
import java.time.LocalDate

class AvklarSakStegTest {

    @BeforeEach
    fun setup() {
        every { avklarTemaRepository.hentTemaAvklaring(any()) } returns null
    }

    @AfterEach
    fun tearDown() {
        clearAllMocks()
    }

    val behandlingsflytClient = mockk<BehandlingsflytKlient>(relaxed = true)
    val journalpostRepository = mockk<JournalpostRepository>()
    val saksnummerRepository: SaksnummerRepository = mockk(relaxed = true)
    val avklarTemaRepository: AvklarTemaRepository = mockk(relaxed = true)
    val avklaringsbehovRepository: AvklaringsbehovRepository = mockk(relaxed = true)
    val unleashGateway: UnleashGateway = mockk(relaxed = true)
    val under18Journalføring = mockk<Under18Journalføring>(relaxed = true)

    val avklarSakSteg = AvklarSakSteg(
        saksnummerRepository,
        journalpostRepository,
        behandlingsflytClient, avklarTemaRepository, avklaringsbehovRepository, unleashGateway, under18Journalføring
    )


    @Test
    fun `når automatisk behandling er mulig etterspørres ny sak uten avklaringsbehov`() {
        val journalpost = TestJournalposter.leggTil().tilJournalpost()

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost
        every { behandlingsflytClient.finnEllerOpprettSak(any(), any()) } returns BehandlingsflytSak(
            "saksnummer", Periode(
                LocalDate.of(2021, 1, 1), LocalDate.of(2022, 1, 1)
            ), null
        )

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 1) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        verify(exactly = 1) { saksnummerRepository.lagreSakVurdering(any(), any()) }

        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    @Test
    fun `når vi ikke kan behandle journalposten automatisk kreves avklaring`() {
        val journalpost = TestJournalposter.papirsøknad().tilJournalpost()

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost

        every { saksnummerRepository.hentKelvinSaker(any()) } returns listOf(mockk())
        every { saksnummerRepository.hentSakVurdering(any()) } returns null

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }

        assertEquals(FantAvklaringsbehov::class.simpleName, resultat::class.simpleName)
        val funnetAvklaringsbehov = resultat.transisjon() as FunnetAvklaringsbehov
        assertThat(funnetAvklaringsbehov.avklaringsbehov()).isEqualTo(Definisjon.AVKLAR_SAK)
    }

    @Test
    fun `når saksnummer er gitt i avklaring går vi videre i flyten`() {
        val journalpost = TestJournalposter.papirsøknad().tilJournalpost()

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost

        every { saksnummerRepository.hentKelvinSaker(any()) } returns listOf(mockk())

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }

        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)

    }

    @Test
    fun `eksisterende saksvurdering med ugyldig orgnummer krever ny avklaring`() {
        val resultat = utførMedEksisterendeVurdering(AvsenderMottakerDto("12345", AvsenderMottakerDto.IdType.ORGNR))

        val funnetAvklaringsbehov = resultat.transisjon() as FunnetAvklaringsbehov
        assertThat(funnetAvklaringsbehov.avklaringsbehov()).isEqualTo(Definisjon.AVKLAR_SAK)
    }

    @Test
    fun `eksisterende saksvurdering med gyldig orgnummer går videre`() {
        val resultat = utførMedEksisterendeVurdering(AvsenderMottakerDto("123456789", AvsenderMottakerDto.IdType.ORGNR))

        assertThat(resultat).isEqualTo(Fullført)
    }

    @Test
    fun `eksisterende saksvurdering med ugyldig fødselsnummer krever ny avklaring`() {
        val resultat = utførMedEksisterendeVurdering(AvsenderMottakerDto("12345", AvsenderMottakerDto.IdType.FNR))

        val funnetAvklaringsbehov = resultat.transisjon() as FunnetAvklaringsbehov
        assertThat(funnetAvklaringsbehov.avklaringsbehov()).isEqualTo(Definisjon.AVKLAR_SAK)
    }

    @Test
    fun `eksisterende saksvurdering med gyldig fødselsnummer går videre`() {
        val resultat = utførMedEksisterendeVurdering(AvsenderMottakerDto("12345678901", AvsenderMottakerDto.IdType.FNR))

        assertThat(resultat).isEqualTo(Fullført)
    }

    private fun utførMedEksisterendeVurdering(avsenderMottaker: AvsenderMottakerDto): StegResultat {
        val journalpost = TestJournalposter.papirsøknad().tilJournalpost()
        val behandlingId = InMemoryBehandlingRepository.opprettBehandling(journalpost.journalpostId, TypeBehandling.Journalføring)
        InMemoryJournalpostRepository.lagre(journalpost)
        InMemoryAvklarTemaRepository.lagreTemaAvklaring(behandlingId, true, Tema.AAP)
        InMemorySaksnummerRepository.lagreKelvinSak(behandlingId, listOf(sak("saksnummer")))
        InMemorySaksnummerRepository.lagreSakVurdering(
            behandlingId,
            Saksvurdering(
                saksnummer = "saksnummer",
                avsenderMottaker = avsenderMottaker,
            )
        )
        val steg = AvklarSakSteg(
            saksnummerRepository = InMemorySaksnummerRepository,
            journalpostRepository = InMemoryJournalpostRepository,
            behandlingsflytClient = BehandlingsflytGatewayMock(),
            avklarTemaRepository = InMemoryAvklarTemaRepository,
            avklaringsbehovRepository = InMemoryAvklaringsbehovRepository,
            unleashGateway = FakeUnleash,
            under18Journalføring = under18JournalføringUtenEksterneKall(),
        )

        return steg.utfør(FlytKontekst(journalpost.journalpostId, behandlingId, TypeBehandling.Journalføring))
    }

    @ParameterizedTest
    @EnumSource(Tema::class, names = ["AAP", "OPP"], mode = EnumSource.Mode.EXCLUDE)
    fun `går videre uten Kelvin-sak for andre temaer`(tema: Tema) {
        val journalpost = TestJournalposter.papirsøknad().copy(tema = "IKKE APP").tilJournalpost()
        every { avklarTemaRepository.hentTemaAvklaring(any()) } returns TemaVurdering(false, tema)

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    @Test
    fun `går videre dersom journalpost er journalført på annet fagsystem`() {
        val journalpost = TestJournalposter.papirsøknad().tilJournalpost().copy(fagsystem = Fagsystem.AO01.name)
        every { avklarTemaRepository.hentTemaAvklaring(any()) } returns TemaVurdering(false, Tema.UKJENT)

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    @Test
    fun `dersom journalposten allerede er journalført på Kelvin-sak skal vi lage en saksavklaring med saksnummeret journalposten er journalført på`() {
        val saksnummer = "saksnummer"
        val journalpost = TestJournalposter.papirsøknad().tilJournalpost()
            .copy(fagsystem = Fagsystem.KELVIN.name, saksnummer = saksnummer, status = Journalstatus.JOURNALFOERT)

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        verify(exactly = 1) {
            saksnummerRepository.lagreSakVurdering(any(), withArg {
                assertThat(it.saksnummer).isEqualTo(saksnummer)
            })
        }

        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    @Test
    fun `legeerklæring med avslag på alle kelvin-saker gir avklaringsbehov`() {
        val journalpost = TestJournalposter.legeerklæring()
            .tilJournalpost()

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost
        every { saksnummerRepository.hentKelvinSaker(any()) } returns listOf(Saksinfo(
            saksnummer = "...",
            periode = Periode(LocalDate.now(), LocalDate.now()),
            avslag = true,
            resultat = null,
            finnesÅpenBehandling = false,
            harRettNåEllerIFramtiden = false
        ))
        every { saksnummerRepository.hentSakVurdering(any()) } returns null

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        assertEquals(FantAvklaringsbehov::class.simpleName, resultat::class.simpleName)
        val funnetAvklaringsbehov = resultat.transisjon() as FunnetAvklaringsbehov
        assertThat(funnetAvklaringsbehov.avklaringsbehov()).isEqualTo(Definisjon.AVKLAR_SAK)
    }

    @Test
    fun `klage med nøyaktig én eksisterende kelvin-sak avklares automatisk mot den saken`() {
        val saksnummer = "saksnummer"
        val journalpost = TestJournalPost(brevkode = Brevkoder.KLAGE).tilJournalpost()

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost
        every { saksnummerRepository.hentSakVurdering(any()) } returns null
        every { saksnummerRepository.hentKelvinSaker(any()) } returns listOf(
            Saksinfo(
                saksnummer = saksnummer,
                periode = Periode(LocalDate.of(2021, 1, 1), LocalDate.of(2022, 1, 1)),
                harRettNåEllerIFramtiden = false
            )
        )
        every { unleashGateway.isEnabled(PostmottakFeature.AutomatiskKlageJournalforing) } returns true

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        verify(exactly = 1) {
            saksnummerRepository.lagreSakVurdering(any(), withArg {
                assertThat(it.saksnummer).isEqualTo(saksnummer)
                assertThat(it.opprettetNy).isFalse()
            })
        }
        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    @Test
    fun `klage uten eksisterende kelvin-sak krever manuell avklaring`() {
        val journalpost = TestJournalPost(brevkode = Brevkoder.KLAGE).tilJournalpost()

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost
        every { saksnummerRepository.hentSakVurdering(any()) } returns null
        every { saksnummerRepository.hentKelvinSaker(any()) } returns emptyList()
        every { unleashGateway.isEnabled(PostmottakFeature.AutomatiskKlageJournalforing) } returns true

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        assertEquals(FantAvklaringsbehov::class.simpleName, resultat::class.simpleName)
        val funnetAvklaringsbehov = resultat.transisjon() as FunnetAvklaringsbehov
        assertThat(funnetAvklaringsbehov.avklaringsbehov()).isEqualTo(Definisjon.AVKLAR_SAK)
    }

    @Test
    fun `klage med flere eksisterende kelvin-saker krever manuell avklaring`() {
        val periode = Periode(LocalDate.of(2021, 1, 1), LocalDate.of(2022, 1, 1))
        val journalpost = TestJournalPost(brevkode = Brevkoder.KLAGE).tilJournalpost()

        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost
        every { saksnummerRepository.hentSakVurdering(any()) } returns null
        every { saksnummerRepository.hentKelvinSaker(any()) } returns listOf(
            Saksinfo(saksnummer = "saksnummer-1", periode = periode, harRettNåEllerIFramtiden = false),
            Saksinfo(saksnummer = "saksnummer-2", periode = periode, harRettNåEllerIFramtiden = false)
        )
        every { unleashGateway.isEnabled(PostmottakFeature.AutomatiskKlageJournalforing) } returns true

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        assertEquals(FantAvklaringsbehov::class.simpleName, resultat::class.simpleName)
        val funnetAvklaringsbehov = resultat.transisjon() as FunnetAvklaringsbehov
        assertThat(funnetAvklaringsbehov.avklaringsbehov()).isEqualTo(Definisjon.AVKLAR_SAK)
    }

    private val periode = Periode(LocalDate.of(2021, 1, 1), LocalDate.of(2022, 1, 1))

    private fun sak(saksnummer: String, resultat: ResultatKode? = null) =
        Saksinfo(saksnummer = saksnummer, periode = periode, resultat = resultat, harRettNåEllerIFramtiden = false)

    private fun utførSøknadOmAapIUtlandet(
        kelvinSaker: List<Saksinfo>,
        toggle: Boolean = true,
        sakVurdering: Saksvurdering? = null,
        kanal: KanalFraKodeverk = KanalFraKodeverk.NAV_NO,
    ): StegResultat {
        val journalpost = TestJournalPost(brevkode = Brevkoder.SØKNAD_OM_AAP_I_UTLANDET, kanal = kanal).tilJournalpost()
        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost
        every { saksnummerRepository.hentSakVurdering(any()) } returns sakVurdering
        every { saksnummerRepository.hentKelvinSaker(any()) } returns kelvinSaker
        every { unleashGateway.isEnabled(PostmottakFeature.AutomatiskJournalforingSoknadUtland) } returns toggle

        return avklarSakSteg.utfør(mockk(relaxed = true))
    }

    private fun assertAvklarSakBehov(resultat: StegResultat) {
        assertEquals(FantAvklaringsbehov::class.simpleName, resultat::class.simpleName)
        assertThat((resultat.transisjon() as FunnetAvklaringsbehov).avklaringsbehov()).isEqualTo(Definisjon.AVKLAR_SAK)
    }

    private fun assertSakValgt(resultat: StegResultat, forventetSaksnummer: String) {
        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        verify(exactly = 1) {
            saksnummerRepository.lagreSakVurdering(any(), withArg {
                assertThat(it.saksnummer).isEqualTo(forventetSaksnummer)
                assertThat(it.opprettetNy).isFalse()
            })
        }
        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    @Test
    fun `søknad om AAP i utlandet journalføres på eneste sak`() {
        assertSakValgt(utførSøknadOmAapIUtlandet(listOf(sak("sak-1"))), "sak-1")
    }

    @Test
    fun `søknad om AAP i utlandet avbryter åpent sakbehov når saken avklares automatisk`() {
        val journalpost = TestJournalPost(brevkode = Brevkoder.SØKNAD_OM_AAP_I_UTLANDET).tilJournalpost()
        val journalpostId = journalpost.journalpostId
        val behandlingId = InMemoryBehandlingRepository.opprettBehandling(journalpostId, TypeBehandling.Journalføring)
        InMemoryJournalpostRepository.lagre(journalpost)
        InMemoryAvklarTemaRepository.lagreTemaAvklaring(behandlingId, true, Tema.AAP)
        val steg = AvklarSakSteg(
            saksnummerRepository = InMemorySaksnummerRepository,
            journalpostRepository = InMemoryJournalpostRepository,
            behandlingsflytClient = BehandlingsflytGatewayMock(),
            avklarTemaRepository = InMemoryAvklarTemaRepository,
            avklaringsbehovRepository = InMemoryAvklaringsbehovRepository,
            unleashGateway = FakeUnleash,
            under18Journalføring = under18JournalføringUtenEksterneKall(),
        )
        InMemorySaksnummerRepository.lagreKelvinSak(behandlingId, listOf(sak("sak-1")))
        InMemoryAvklaringsbehovRepository.opprett(behandlingId, Definisjon.AVKLAR_SAK, StegType.AVKLAR_SAK)

        val resultat = steg.utfør(FlytKontekst(journalpostId, behandlingId, TypeBehandling.Journalføring))

        assertThat(resultat).isEqualTo(Fullført)
        assertThat(InMemoryAvklaringsbehovRepository.hentAvklaringsbehovene(behandlingId).åpne()).isEmpty()
    }

    @Test
    fun `søknad om AAP i utlandet journalføres på sak som ikke er trukket når det også finnes en trukket sak`() {
        val resultat = utførSøknadOmAapIUtlandet(listOf(sak("trukket", ResultatKode.TRUKKET), sak("gyldig")))

        assertSakValgt(resultat, "gyldig")
    }

    @Test
    fun `søknad om AAP i utlandet feiler når det finnes flere saker som ikke er trukket`() {
        assertThrows<IllegalStateException> {
            utførSøknadOmAapIUtlandet(listOf(sak("sak-1"), sak("sak-2", ResultatKode.INNVILGET)))
        }

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
    }

    @Test
    fun `søknad om AAP i utlandet med bare trukne saker krever manuell avklaring`() {
        val resultat = utførSøknadOmAapIUtlandet(listOf(sak("trukket-1", ResultatKode.TRUKKET), sak("trukket-2", ResultatKode.TRUKKET)))

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        assertAvklarSakBehov(resultat)
    }

    @Test
    fun `søknad om AAP i utlandet uten saker krever manuell avklaring`() {
        val resultat = utførSøknadOmAapIUtlandet(emptyList())

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        verify(exactly = 0) { behandlingsflytClient.finnEllerOpprettSak(any(), any()) }
        assertAvklarSakBehov(resultat)
    }

    @Test
    fun `søknad om AAP i utlandet med eksisterende saksvurdering lagrer ikke på nytt`() {
        val resultat = utførSøknadOmAapIUtlandet(emptyList(), sakVurdering = Saksvurdering("sak-1", false))

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    @Test
    fun `søknad om AAP i utlandet krever manuell avklaring når feature-toggle er skrudd av`() {
        val resultat = utførSøknadOmAapIUtlandet(listOf(sak("sak-1")), toggle = false)

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        assertAvklarSakBehov(resultat)
    }

    @Test
    fun `søknad om AAP i utlandet på papir journalføres på eneste sak`() {
        assertSakValgt(utførSøknadOmAapIUtlandet(listOf(sak("sak-1")), kanal = KanalFraKodeverk.SKAN_NETS), "sak-1")
    }

    @Test
    fun `ugyldig journalpost for søknad om AAP i utlandet gir ingen sakvalg`() {
        val journalpost = TestJournalPost(brevkode = Brevkoder.SØKNAD_OM_AAP_I_UTLANDET, status = Journalstatus.AVBRUTT)
            .tilJournalpost()
        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost
        every { unleashGateway.isEnabled(PostmottakFeature.AutomatiskJournalforingSoknadUtland) } returns true

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    @Test
    fun `søknad om AAP i utlandet som er journalført utenfor Kelvin gir ingen sakvalg`() {
        val journalpost = TestJournalPost(brevkode = Brevkoder.SØKNAD_OM_AAP_I_UTLANDET, status = Journalstatus.JOURNALFOERT)
            .tilJournalpost().copy(fagsystem = Fagsystem.AO01.name)
        every { journalpostRepository.hentHvisEksisterer(any() as BehandlingId) } returns journalpost
        every { unleashGateway.isEnabled(PostmottakFeature.AutomatiskJournalforingSoknadUtland) } returns true

        val resultat = avklarSakSteg.utfør(mockk(relaxed = true))

        verify(exactly = 0) { saksnummerRepository.lagreSakVurdering(any(), any()) }
        assertEquals(Fullført::class.simpleName, resultat::class.simpleName)
    }

    private fun under18JournalføringUtenEksterneKall(): Under18Journalføring {
        val persondataGateway = object : PersondataGateway {
            override fun hentPersonBolk(personidenter: List<String>): Map<String, NavnMedIdent?>? =
                error("Ikke brukt i testen")

            override fun hentFødselsdato(personident: String): LocalDate? = error("Ikke brukt i testen")
            override fun hentNavn(personident: String): Navn? = error("Ikke brukt i testen")
            override fun hentGeografiskTilknytning(personident: String): GeografiskTilknytning? =
                error("Ikke brukt i testen")

            override fun hentAlleIdenterForPerson(ident: String): List<Ident> = error("Ikke brukt i testen")
            override fun hentAdressebeskyttelseOgGeolokasjon(ident: Ident): GeografiskTilknytningOgAdressebeskyttelse =
                error("Ikke brukt i testen")

            override fun hentForeldreansvar(personident: String): List<Foreldreansvar> =
                error("Ikke brukt i testen")

            override fun hentForelderPersonopplysninger(personident: String): ForelderPersonopplysninger =
                error("Ikke brukt i testen")
        }
        val journalpostGateway = object : JournalpostGateway {
            override fun hentJournalpost(journalpostId: JournalpostId): SafJournalpost = error("Ikke brukt i testen")
            override fun hentSaker(fnr: String): List<SafSak> = error("Ikke brukt i testen")
            override fun hentTilknyttedeJournalposter(dokumentInfoId: DokumentInfoId): List<SafTilknyttetJournalpost> =
                error("Ikke brukt i testen")
        }

        return Under18Journalføring(
            under18Repository = InMemoryUnder18Repository,
            behandlingRepository = InMemoryBehandlingRepository,
            flytJobbRepository = InMemoryFlytJobbRepository,
            journalpostService = JournalpostService(
                journalpostGateway = journalpostGateway,
                personService = PersonService(InMemoryPersonRepository, persondataGateway),
            ),
            behandlingsflytGateway = BehandlingsflytGatewayMock(),
            persondataGateway = persondataGateway,
            klokke = object : Klokke {
                override fun dagensDato() = LocalDate.now()
            },
            unleashGateway = FakeUnleash,
        )
    }

}
