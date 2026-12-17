package no.nav.aap.fordeler

import no.nav.aap.arenaoppslag.kontrakt.apiv1.SisteSakDetaljer
import no.nav.aap.fordeler.arena.AapSystem
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.lookup.repository.RepositoryProvider
import no.nav.aap.postmottak.Fagsystem
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostService
import no.nav.aap.postmottak.gateway.ArenaoppslagGateway
import no.nav.aap.postmottak.gateway.BehandlingsflytGateway
import no.nav.aap.postmottak.gateway.SafJournalpost
import no.nav.aap.postmottak.gateway.hoveddokument
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Person
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import org.slf4j.LoggerFactory
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.absoluteValue

enum class FordelingÅrsak {
    ManueltFordeltTilArena,
    ManueltFordeltTilKelvin,
    HarSakIKelvin,
    HarIkkeArenaHistorikk,
    HarVedtakUnderBehandlingIArena,
    HarLøpendeIkkeOrdinærAAP,
    HarIkkeOrdinærRettSiste52Uker,
    HarIkkeVurdert11_12ForBehandlingSomHarNåddMaksdato,
    MerEnn12UkerIgjenAvOrdinærKvote,
    RestkvoteEtterTilDatoForGjeldendeVedtak,
    OppfyltEllerIkkeVurdert11_12ForOrdinærSak,
    HarVurdert11_12TilIkkeOppfyltForOrdinærSak,
    HarBruktOpp11_12Kvote,
    HarGjenstående11_12KvoteOgVedtakVarerIkkeTilMaksdato
}

data class FordelingResultat(val årsak: FordelingÅrsak, val system: AapSystem)

class FordelerService(
    private val behandlingsflytKlient: BehandlingsflytGateway,
    private val journalpostService: JournalpostService,
    private val manuellFordelingRepository: ManuellFordelingRepository,
    private val arenaoppslagGateway: ArenaoppslagGateway
) {
    private val log = LoggerFactory.getLogger(javaClass)
    private val toleranseForLikeDatoer = 5

    constructor(repositoryProvider: RepositoryProvider, gatewayProvider: GatewayProvider) : this(
        behandlingsflytKlient = gatewayProvider.provide(BehandlingsflytGateway::class),
        journalpostService = JournalpostService.konstruer(repositoryProvider, gatewayProvider),
        manuellFordelingRepository = repositoryProvider.provide(ManuellFordelingRepository::class),
        arenaoppslagGateway = gatewayProvider.provide(ArenaoppslagGateway::class)
    )

    suspend fun utledFordelingForSøknad(journalpostId: JournalpostId): FordelingResultat {
        val fordelingÅrsak = utledFordelingÅrsak(journalpostId)
        val fagsystem = mapFordelingÅrsakTilFagsystem(fordelingÅrsak)
        log.info("Ny flyt for fordeling for journalpost $journalpostId: årsak=$fordelingÅrsak, fagsystem=$fagsystem")
        return FordelingResultat(fordelingÅrsak, fagsystem)
    }

    private suspend fun utledFordelingÅrsak(journalpostId: JournalpostId): FordelingÅrsak {
        val safJournalpost = journalpostService.hentSafJournalpost(journalpostId)
        val journalpost = journalpostService.tilJournalpostMedDokumentTitler(safJournalpost)


        if (!erSøknad(safJournalpost)) {
            throw IllegalStateException("Skal bare vurdere fordeling for søknader")
        }

        // Sjekker først reglene som ikke krever full Arenahistorikk for å redusere antall oppslag
        return when {
            erManueltOverstyrtTilArena(journalpost.person.identer()) -> FordelingÅrsak.ManueltFordeltTilArena
            erManueltOverstyrtTilKelvin(journalpost.person.identer()) -> FordelingÅrsak.ManueltFordeltTilKelvin
            harSakIKelvin(journalpost.person.identer()) -> FordelingÅrsak.HarSakIKelvin
            !harArenaHistorikk(journalpost.person) -> FordelingÅrsak.HarIkkeArenaHistorikk
            else -> utledFordelingForSøknadMedArenahistorikk(journalpost.person, journalpost.mottattDato)
        }
    }

    private suspend fun utledFordelingForSøknadMedArenahistorikk(
        person: Person,
        mottattDato: LocalDate
    ): FordelingÅrsak {
        val sakOgVedtakInfo = arenaoppslagGateway.hentSakOgVedtakInfo(person, mottattDato)
        val sisteSakOgVedtak = sakOgVedtakInfo.sisteSakOgVedtak
        // tidlig return for når Arena-vedtak er under behandling
        if (sakOgVedtakInfo.harVedtakUnderBehandling) {
            return FordelingÅrsak.HarVedtakUnderBehandlingIArena
        }

        // TODO Avklar: vet vi her at bruker må ha minst ett innvilget AAP-vedtak, gitt at bruker har Arena-historikk og ingen vedtak under behandling?
        requireNotNull(sisteSakOgVedtak) { "Feil i fordelingsflyten: Prøver å finne ut om bruker har løpende, ikke-ordinær AAP, men siste vedtak på brukeren finnes ikke" }
        return when {
            harLøpendeIkkeOrdinærAAP(sisteSakOgVedtak, mottattDato) ->
                FordelingÅrsak.HarLøpendeIkkeOrdinærAAP

            !harOrdinærRettSiste52Uker(sisteSakOgVedtak, mottattDato) ->
                FordelingÅrsak.HarIkkeOrdinærRettSiste52Uker

            gjenståendeKvoteMerEnn12Uker(sisteSakOgVedtak, mottattDato) ->
                FordelingÅrsak.MerEnn12UkerIgjenAvOrdinærKvote

            harGjenståendePåOrdinærKvote(sisteSakOgVedtak, mottattDato) ->
                vurderMedGjenståendePåOrdinærKvote(sisteSakOgVedtak)

            else ->
                vurderUtenGjenståendePåOrdinærKvote(sisteSakOgVedtak, mottattDato)
        }
    }

    private fun vurderMedGjenståendePåOrdinærKvote(
        sisteSakOgVedtak: SisteSakDetaljer,
    ): FordelingÅrsak {
        return when {
            harMerKvoteEtterTilDatoForVedtak(sisteSakOgVedtak) ->
                FordelingÅrsak.RestkvoteEtterTilDatoForGjeldendeVedtak

            !harVurdert11_12(sisteSakOgVedtak) || harVurdert11_12TilJa(sisteSakOgVedtak) ->
                FordelingÅrsak.OppfyltEllerIkkeVurdert11_12ForOrdinærSak

            else ->
                FordelingÅrsak.HarVurdert11_12TilIkkeOppfyltForOrdinærSak
        }
    }

    private fun vurderUtenGjenståendePåOrdinærKvote(
        sisteSakOgVedtak: SisteSakDetaljer,
        mottattDato: LocalDate,
    ): FordelingÅrsak {
        return when {
            !harVurdert11_12(sisteSakOgVedtak) -> FordelingÅrsak.HarIkkeVurdert11_12ForBehandlingSomHarNåddMaksdato
            harVurdert11_12TilNei(sisteSakOgVedtak) ->
                FordelingÅrsak.HarVurdert11_12TilIkkeOppfyltForOrdinærSak

            harVurdert11_12TilJa(sisteSakOgVedtak) ->
                vurderMedInnvilget11_12Unntak(sisteSakOgVedtak, mottattDato)

            else -> error("Kunne ikke utlede fordeling for søknad")
        }
    }

    private fun vurderMedInnvilget11_12Unntak(
        sisteSakOgVedtak: SisteSakDetaljer,
        mottattDato: LocalDate,
    ): FordelingÅrsak {
        return when {
            harBruktOpp11_12Kvote(sisteSakOgVedtak, mottattDato) ->
                FordelingÅrsak.HarBruktOpp11_12Kvote

            vedtak11_12VarerTilMaksdato(sisteSakOgVedtak) ->
                FordelingÅrsak.HarBruktOpp11_12Kvote

            else ->
                FordelingÅrsak.HarGjenstående11_12KvoteOgVedtakVarerIkkeTilMaksdato
        }
    }

    private fun mapFordelingÅrsakTilFagsystem(fordelingÅrsak: FordelingÅrsak): AapSystem {
        return when (fordelingÅrsak) {
            FordelingÅrsak.ManueltFordeltTilArena,
            FordelingÅrsak.HarVedtakUnderBehandlingIArena,
            FordelingÅrsak.HarLøpendeIkkeOrdinærAAP,
            FordelingÅrsak.MerEnn12UkerIgjenAvOrdinærKvote,
            FordelingÅrsak.RestkvoteEtterTilDatoForGjeldendeVedtak,
            FordelingÅrsak.OppfyltEllerIkkeVurdert11_12ForOrdinærSak,
            FordelingÅrsak.HarGjenstående11_12KvoteOgVedtakVarerIkkeTilMaksdato,
            FordelingÅrsak.HarIkkeVurdert11_12ForBehandlingSomHarNåddMaksdato -> AapSystem.ARENA

            FordelingÅrsak.ManueltFordeltTilKelvin,
            FordelingÅrsak.HarIkkeArenaHistorikk,
            FordelingÅrsak.HarIkkeOrdinærRettSiste52Uker,
            FordelingÅrsak.HarSakIKelvin,
            FordelingÅrsak.HarBruktOpp11_12Kvote,
            FordelingÅrsak.HarVurdert11_12TilIkkeOppfyltForOrdinærSak -> AapSystem.KELVIN
        }
    }


    private fun erManueltOverstyrtTilArena(identer: List<Ident>): Boolean {
        return identer.any { manuellFordelingRepository.fordelTilFagsystem(it) == Fagsystem.arena }
    }

    private fun erManueltOverstyrtTilKelvin(identer: List<Ident>): Boolean {
        return identer.any { manuellFordelingRepository.fordelTilFagsystem(it) == Fagsystem.kelvin }
    }

    private fun harSakIKelvin(identer: List<Ident>): Boolean {
        return identer.any { ident ->
            behandlingsflytKlient.finnSaker(ident).isNotEmpty()
        }
    }

    private fun erSøknad(safJournalpost: SafJournalpost): Boolean {
        val brevkode = safJournalpost.hoveddokument()?.brevkode
        return brevkode == Brevkoder.SØKNAD.kode
    }

    private suspend fun harArenaHistorikk(person: Person): Boolean {
        return arenaoppslagGateway.harHistorikk(person)
    }

    private fun harLøpendeIkkeOrdinærAAP(
        sisteSakOgVedtak: SisteSakDetaljer,
        mottattSøknadDato: LocalDate
    ): Boolean {
        val tilDatoForSisteVedtak = requireNotNull(sisteSakOgVedtak.sisteVedtak.til) {
            "Feil i fordelingsflyten: prøver å sjekke om vedtak har ordinær rett siste 52 uker, men vedtak har ikke til-dato"
        }
        return tilDatoForSisteVedtak.isAfter(mottattSøknadDato) &&
                (sisteSakOgVedtak.erSykepengeErstatning() ||
                        sisteSakOgVedtak.erFerdigAvklart() || sisteSakOgVedtak.utredesForUfor())
    }

    private fun harOrdinærRettSiste52Uker(
        sisteSakOgVedtak: SisteSakDetaljer,
        søknadMottattDato: LocalDate
    ): Boolean {
        if (sisteSakOgVedtak.erSykepengeErstatning() || sisteSakOgVedtak.erFerdigAvklart() || sisteSakOgVedtak.utredesForUfor()) {
            // TODO: bør man egentlig sjekke på alle vedtak på sak?
            return false
        }

        require(sisteSakOgVedtak.erUnderArbeidsAvklaring() || sisteSakOgVedtak.erUnderArbeidsUtprøving()) { "Feil i fordelingsflyten: prøver å sjekke om vedtak har ordinær rett siste 52 uker, men vedtak er ikke AU/UA" }
        val tilDato = requireNotNull(sisteSakOgVedtak.sisteVedtak.til) {
            "Feil i fordelingsflyten: kan ikke sjekke om vedtak har ordinær rett siste 52 uker uten til-dato på vedtaket."
        }
        return tilDato.isAfter(søknadMottattDato.minusWeeks(52))
    }

    private fun gjenståendeKvoteMerEnn12Uker(
        sisteSakOgVedtak: SisteSakDetaljer,
        søknadMottattDato: LocalDate
    ): Boolean {
        val maksDato = requireNotNull(sisteSakOgVedtak.sisteVedtak.maxdatoOrdinaer) {
            "Feil i fordelingsflyten: prøver å sjekke gjenstående tid på ordinær kvote på vedtak uten maksdato ordinær"
        }
        return maksDato.isAfter(søknadMottattDato.plusWeeks(12)) &&
                sisteSakOgVedtak.unntaksvilkaarInnvilget == null
    }

    private fun harGjenståendePåOrdinærKvote(
        sisteSakOgVedtak: SisteSakDetaljer,
        søknadMottattDato: LocalDate
    ): Boolean {
        val maksdatoOrdinær = requireNotNull(sisteSakOgVedtak.sisteVedtak.maxdatoOrdinaer) {
            "Feil i fordelingsflyt: prøver å sjekke gjenstående tid på ordinær kvote på vedtak uten maksdato ordinær"
        }
        return maksdatoOrdinær.isAfter(
            søknadMottattDato
        )
    }

    private fun harMerKvoteEtterTilDatoForVedtak(
        sisteSakOgVedtak: SisteSakDetaljer,
    ): Boolean {
        val vedtak = sisteSakOgVedtak.sisteVedtak
        val tilDato = requireNotNull(vedtak.til) {
            "Feil i fordelingsflyten: prøver å sjekke om det finnes mer kvote etter til-dato for vedtak, men til-dato er null"
        }

        val maksdatoOrdinær = requireNotNull(vedtak.maxdatoOrdinaer) {
            "Feil i fordelingsflyten: prøver å sjekke om det finnes mer kvote etter til-dato for vedtak, men maksdatoOrdinær er null"
        }

        return avstandIDager(tilDato, maksdatoOrdinær) > toleranseForLikeDatoer
    }

    private fun harVurdert11_12TilNei(
        sisteSakOgVedtak: SisteSakDetaljer,
    ): Boolean = sisteSakOgVedtak.unntaksvilkaarIkkeOppfylt()

    private fun harVurdert11_12TilJa(
        sisteSakOgVedtak: SisteSakDetaljer,
    ) = sisteSakOgVedtak.unntaksvilkaarOppfylt()

    private fun harVurdert11_12(
        sisteSakOgVedtak: SisteSakDetaljer,
    ): Boolean {
        return sisteSakOgVedtak.unntaksvilkaarInnvilget != null
    }

    private fun harBruktOpp11_12Kvote(
        sisteSakOgVedtak: SisteSakDetaljer,
        søknadMottattDato: LocalDate
    ): Boolean {
        require(harVurdert11_12TilJa(sisteSakOgVedtak)) { "Kan ikke sjekke om 11-12 kvote er brukt opp for sak som ikke har innvilget 11-12" }
        requireNotNull(sisteSakOgVedtak.sisteVedtak.maxdatoUnntak) {
            "Feil i fordelingsflyten: prøver å sjekke om 11-12 kvote er brukt opp, men maksdatoUnntak er null"
        }
        return søknadMottattDato.isAfter(sisteSakOgVedtak.sisteVedtak.maxdatoUnntak)
    }

    private fun vedtak11_12VarerTilMaksdato(
        sisteSakOgVedtak: SisteSakDetaljer,
    ): Boolean {
        val tilDato = requireNotNull(sisteSakOgVedtak.sisteVedtak.til) {
            "Feil i fordelingsflyten: prøver å sjekke om 11-12 vedtak varer til maksdato, men til-dato er null"
        }
        val maksdatoUnntak = requireNotNull(sisteSakOgVedtak.sisteVedtak.maxdatoUnntak) {
            "Feil i fordelingsflyten: prøver å sjekke om 11-12 vedtak varer til maksdato, men maksdatoUnntak er null"
        }
        return avstandIDager(tilDato, maksdatoUnntak) <= toleranseForLikeDatoer
    }


    private fun avstandIDager(førsteDato: LocalDate, andreDato: LocalDate): Long {
        return ChronoUnit.DAYS.between(førsteDato, andreDato).absoluteValue
    }
}