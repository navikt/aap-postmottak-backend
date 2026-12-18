package no.nav.aap.fordeler

import kotlinx.coroutines.runBlocking
import no.nav.aap.arenaoppslag.kontrakt.apiv1.ArenaVedtak
import no.nav.aap.arenaoppslag.kontrakt.apiv1.HistorikkStatusDetaljResponse
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SakOgVedtakInfoResponse
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SignifikantHistorikkResponse
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SisteSakDetaljer
import no.nav.aap.arenaoppslag.kontrakt.apiv1.TelleverkForPerson
import no.nav.aap.arenaoppslag.kontrakt.apiv1.VedtakMedMaksdato
import no.nav.aap.fordeler.arena.AapSystem
import no.nav.aap.postmottak.Fagsystem
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostService
import no.nav.aap.postmottak.gateway.ArenaoppslagGateway
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Person
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.test.FakeUnleash
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.inmemoryrepo.inMemoryRepositoryProvider
import no.nav.aap.postmottak.test.modell.TestKelvinSak
import no.nav.aap.postmottak.test.modell.TestPersoner
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate

@Fakes
class FordelerServiceTest {
    private val mottattDato = LocalDate.of(2026, 6, 1)
    private val gatewayProvider = defaultGatewayProvider { register<FakeUnleash>() }

    @Test
    fun `manuell Arena-overstyring vinner over eksisterende Kelvin-sak`() = runBlocking<Unit> {
        val resultat = fordel(overstyring = Fagsystem.arena, harKelvinSak = true, harArenaHistorikk = true)

        assertThat(resultat).isEqualTo(FordelingResultat(FordelingÅrsak.ManueltFordeltTilArena, AapSystem.ARENA))
    }

    @Test
    fun `manuell Kelvin-overstyring gir Kelvin`() = runBlocking<Unit> {
        val resultat = fordel(overstyring = Fagsystem.kelvin, harArenaHistorikk = true)

        assertThat(resultat).isEqualTo(FordelingResultat(FordelingÅrsak.ManueltFordeltTilKelvin, AapSystem.KELVIN))
    }

    @Test
    fun `eksisterende Kelvin-sak gir Kelvin `() = runBlocking<Unit> {
        val resultat = fordel(harKelvinSak = true, harArenaHistorikk = true)

        assertThat(resultat).isEqualTo(FordelingResultat(FordelingÅrsak.HarSakIKelvin, AapSystem.KELVIN))
    }

    @Test
    fun `ingen Arena-historikk gir Kelvin`() = runBlocking<Unit> {
        val resultat = fordel(sisteSakOgVedtak = null, harArenaHistorikk = false)

        assertThat(resultat).isEqualTo(FordelingResultat(FordelingÅrsak.HarIkkeArenaHistorikk, AapSystem.KELVIN))
    }

    @Test
    fun `vedtak under behandling i Arena gir Arena selv om siste vedtak mangler`() = runBlocking<Unit> {
        val resultat = fordel(sisteSakOgVedtak = null, harVedtakUnderBehandling = true)

        assertThat(resultat).isEqualTo(
            FordelingResultat(FordelingÅrsak.HarVedtakUnderBehandlingIArena, AapSystem.ARENA)
        )
    }

    @Test
    fun `løpende sykepengeerstatning gir Arena`() = runBlocking<Unit> {
        val resultat =
            fordel(sisteSakOgVedtak = sakMedVedtak(aktivitetsfase = "SPE", tilDato = mottattDato.plusWeeks(1)))

        assertThat(resultat).isEqualTo(FordelingResultat(FordelingÅrsak.HarLøpendeIkkeOrdinærAAP, AapSystem.ARENA))
    }

    @Test
    fun `ordinært vedtak som sluttet for nøyaktig 52 uker siden gir Kelvin`() = runBlocking<Unit> {
        val tilDato = mottattDato.minusWeeks(52)
        val resultat = fordel(sisteSakOgVedtak = sakMedVedtak(tilDato = tilDato, maksdatoOrdinær = tilDato))

        assertThat(resultat).isEqualTo(
            FordelingResultat(
                FordelingÅrsak.HarIkkeOrdinærRettSiste52Uker,
                AapSystem.KELVIN
            )
        )
    }

    @Test
    fun `ordinært vedtak som sluttet for under 52 uker siden Arena når unntak ikke er vurdert`() =
        runBlocking<Unit> {
            val tilDato = mottattDato.minusWeeks(3)
            val resultat = fordel(
                sisteSakOgVedtak = sakMedVedtak(
                    tilDato = tilDato,
                    maksdatoOrdinær = tilDato,
                    maksdatoUnntak = null
                )
            )
            assertThat(resultat).isEqualTo(
                FordelingResultat(FordelingÅrsak.HarIkkeVurdert11_12ForBehandlingSomHarNåddMaksdato, AapSystem.ARENA)
            )
        }

    @Test
    fun `hvis under 12 uker igjen av ordinærkvote og unntak ikke vurdert, send til Arena`() = runBlocking<Unit> {
        val maksdatoOrdinær = mottattDato.plusWeeks(11)
        val resultat = fordel(sisteSakOgVedtak = sakMedVedtak(maksdatoOrdinær = maksdatoOrdinær, maksdatoUnntak = null))

        assertThat(resultat).isEqualTo(
            FordelingResultat(FordelingÅrsak.OppfyltEllerIkkeVurdert11_12ForOrdinærSak, AapSystem.ARENA)
        )
    }

    @Test
    fun `hvis mer enn 12 uker igjen av ordinær kvote, send til Arena`() = runBlocking<Unit> {
        val maksdatoOrdinær = mottattDato.plusWeeks(12).plusDays(1)
        val resultat = fordel(sisteSakOgVedtak = sakMedVedtak(maksdatoOrdinær = maksdatoOrdinær))

        assertThat(resultat).isEqualTo(
            FordelingResultat(FordelingÅrsak.MerEnn12UkerIgjenAvOrdinærKvote, AapSystem.ARENA)
        )
    }

    @Test
    fun `til-dato seks dager før maksdato sendes til Arena pga restkvote`() = runBlocking<Unit> {
        val maksdatoOrdinær = mottattDato.plusWeeks(4)
        val sak = sakMedVedtak(
            maksdatoOrdinær = maksdatoOrdinær,
            tilDato = maksdatoOrdinær.minusDays(6),
        )
        val resultat = fordel(sisteSakOgVedtak = sak)

        assertThat(resultat).isEqualTo(
            FordelingResultat(FordelingÅrsak.RestkvoteEtterTilDatoForGjeldendeVedtak, AapSystem.ARENA)
        )
    }

    @Test
    fun `til-dato fire dager før maksdato sendes ikke til Arena pga restkvote`() = runBlocking<Unit> {
        val maksdatoOrdinær = mottattDato.plusWeeks(4)
        val sak = sakMedVedtak(
            maksdatoOrdinær = maksdatoOrdinær,
            tilDato = maksdatoOrdinær.minusDays(4),
        )
        val resultat = fordel(sisteSakOgVedtak = sak)

        assertThat(resultat).isEqualTo(
            FordelingResultat(FordelingÅrsak.OppfyltEllerIkkeVurdert11_12ForOrdinærSak, AapSystem.ARENA)
        )
    }

    @Test
    fun `ordinær maksdato lik mottaksdato + 11-12-unntak ikke vurdert = Arena`() = runBlocking<Unit> {
        val sak = sakMedVedtak(maksdatoOrdinær = mottattDato, unntakInnvilget = null)
        val resultat = fordel(sisteSakOgVedtak = sak)

        assertThat(resultat).isEqualTo(
            FordelingResultat(FordelingÅrsak.HarIkkeVurdert11_12ForBehandlingSomHarNåddMaksdato, AapSystem.ARENA)
        )
    }

    @Test
    fun `ordinær maksdato lik mottaksdato + 11-12-unntak vurdert til ikke oppfylt = Kelvin`() = runBlocking<Unit> {
        val sak = sakMedVedtak(maksdatoOrdinær = mottattDato, unntakInnvilget = false)
        val resultat = fordel(sisteSakOgVedtak = sak)

        assertThat(resultat).isEqualTo(
            FordelingResultat(FordelingÅrsak.HarVurdert11_12TilIkkeOppfyltForOrdinærSak, AapSystem.KELVIN)
        )
    }

    @Test
    fun `innvilget 11-12-unntak + unntakskvote brukt opp = Kelvin`() =
        runBlocking<Unit> {
            val sak = sakMedVedtak(
                maksdatoOrdinær = mottattDato.minusYears(1).plusWeeks(4),
                maksdatoUnntak = mottattDato.minusDays(3),
                unntakInnvilget = true,
            )

            assertThat(fordel(sisteSakOgVedtak = sak))
                .isEqualTo(FordelingResultat(FordelingÅrsak.HarBruktOpp11_12Kvote, AapSystem.KELVIN))
        }

    @Test
    fun `innvilget unntak med maksdato ulik vedtakets til-dato gir Arena`() = runBlocking<Unit> {
        val maksdatoUnntak = mottattDato.plusWeeks(26)
        val sak = sakMedVedtak(
            maksdatoOrdinær = mottattDato.minusDays(1),
            maksdatoUnntak = maksdatoUnntak,
            tilDato = maksdatoUnntak.minusDays(10),
            unntakInnvilget = true,
        )

        assertThat(fordel(sisteSakOgVedtak = sak)).isEqualTo(
            FordelingResultat(
                FordelingÅrsak.HarGjenstående11_12KvoteOgVedtakVarerIkkeTilMaksdato,
                AapSystem.ARENA
            )
        )
    }

    @Test
    fun `innvilget unntak med maksdato nære vedtakets til-dato gir Kelvin`() = runBlocking<Unit> {
        val maksdatoUnntak = mottattDato.plusWeeks(26)
        val sak = sakMedVedtak(
            maksdatoOrdinær = mottattDato.minusDays(1),
            maksdatoUnntak = maksdatoUnntak,
            tilDato = maksdatoUnntak.minusDays(3),
            unntakInnvilget = true,
        )

        assertThat(fordel(sisteSakOgVedtak = sak)).isEqualTo(
            FordelingResultat(
                FordelingÅrsak.HarBruktOpp11_12Kvote,
                AapSystem.KELVIN
            )
        )
    }

    private suspend fun fordel(
        overstyring: Fagsystem? = null,
        harKelvinSak: Boolean = false,
        sisteSakOgVedtak: SisteSakDetaljer? = null,
        harVedtakUnderBehandling: Boolean = false,
        harArenaHistorikk: Boolean = sisteSakOgVedtak != null || harVedtakUnderBehandling,
    ): FordelingResultat {
        val søker = TestPersoner.leggTil {
            if (harKelvinSak) kelvinSak = TestKelvinSak()
        }
        val søknad = TestJournalposter.leggTil {
            person = søker
            digitalSøknad()
            mottattTid = mottattDato.atTime(10, 0)
        }
        val fordelerService = FordelerService(
            behandlingsflytKlient = gatewayProvider.provide(),
            journalpostService = JournalpostService.konstruer(inMemoryRepositoryProvider, gatewayProvider),
            manuellFordelingRepository = object : ManuellFordelingRepository {
                override fun fordelTilFagsystem(ident: Ident): Fagsystem? =
                    overstyring.takeIf { ident.identifikator == søker.aktivIdent().identifikator }
            },
            arenaoppslagGateway = ArenaoppslagFake(harArenaHistorikk, sisteSakOgVedtak, harVedtakUnderBehandling),
        )

        return fordelerService.utledFordelingForSøknad(søknad.journalpostId())
    }

    private fun sakMedVedtak(
        aktivitetsfase: String = "AU",
        maksdatoOrdinær: LocalDate = mottattDato.plusWeeks(4),
        maksdatoUnntak: LocalDate? = null,
        tilDato: LocalDate = maksdatoOrdinær,
        unntakInnvilget: Boolean? = null,
    ): SisteSakDetaljer {
        val sakId = 1234
        val fraDato = tilDato.minusYears(1)
        val sisteVedtak = VedtakMedMaksdato(
            vedtakId = 1,
            aktfaseKode = aktivitetsfase,
            vedtaktypeKode = "O",
            vedtakstatuskode = "IVERK",
            fra = fraDato,
            til = tilDato,
            maxdatoOrdinaer = maksdatoOrdinær,
            maxdatoUnntak = maksdatoUnntak,
            maxdatoAap = maksdatoUnntak ?: maksdatoOrdinær,
        )
        return SisteSakDetaljer(
            sakId = sakId,
            saknummer = "2024-1234",
            sakStatus = "AKTIV",
            sakRegistrert = fraDato,
            sakAvsluttet = null,
            unntaksvilkaarGjelderFra = maksdatoUnntak?.let { maksdatoOrdinær.plusDays(1) },
            unntaksvilkaarInnvilget = unntakInnvilget,
            sisteVedtak = sisteVedtak,
            vedtakene = listOf(
                ArenaVedtak(
                    sakId = sakId,
                    statusKode = sisteVedtak.vedtakstatuskode,
                    vedtaktypeKode = sisteVedtak.vedtaktypeKode,
                    fraOgMed = sisteVedtak.fra,
                    tilDato = sisteVedtak.til,
                    rettighetkode = "AAP",
                    utfallkode = "JA",
                    vedtakId = sisteVedtak.vedtakId,
                    aktivitetsfaseKode = sisteVedtak.aktfaseKode,
                )
            ),
        )
    }

    private class ArenaoppslagFake(
        private val harArenaHistorikk: Boolean,
        private val sisteSakOgVedtak: SisteSakDetaljer?,
        private val harVedtakUnderBehandling: Boolean,
    ) : ArenaoppslagGateway {
        override suspend fun harHistorikk(person: Person): Boolean = harArenaHistorikk

        override suspend fun harSignifikantHistorikk(
            person: Person,
            mottattDato: LocalDate
        ): SignifikantHistorikkResponse =
            error("Forventet ikke oppslag av signifikant historikk")

        override suspend fun historikkStatusDetalj(person: Person, mottattDato: LocalDate) =
            HistorikkStatusDetaljResponse(
                telleverk = TelleverkForPerson(0, 0),
                sisteSakOgVedtak = checkNotNull(sisteSakOgVedtak) { "Forventet ikke detaljoppslag i Arena" },
                sisteUtbetalingDato = null,
            )

        override suspend fun hentSakOgVedtakInfo(
            person: Person,
            mottattDato: LocalDate
        ): SakOgVedtakInfoResponse = SakOgVedtakInfoResponse(
            sisteSakOgVedtak = sisteSakOgVedtak,
            harVedtakUnderBehandling = harVedtakUnderBehandling,
        )
    }
}
