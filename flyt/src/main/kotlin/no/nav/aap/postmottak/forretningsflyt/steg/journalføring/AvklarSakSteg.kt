package no.nav.aap.postmottak.forretningsflyt.steg.journalføring

import no.nav.aap.behandlingsflyt.kontrakt.statistikk.ResultatKode
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.lookup.repository.RepositoryProvider
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovRepository
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksinfo
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.tillaterAutomatiskBehandlingAvLegeerklæring
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.AvklarTemaRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.Tema
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.TemaVurdering
import no.nav.aap.postmottak.flyt.steg.BehandlingSteg
import no.nav.aap.postmottak.flyt.steg.FlytSteg
import no.nav.aap.postmottak.flyt.steg.Fullført
import no.nav.aap.postmottak.flyt.steg.StegResultat
import no.nav.aap.postmottak.gateway.BehandlingsflytGateway
import no.nav.aap.postmottak.gateway.Fagsystem
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Journalpost
import no.nav.aap.postmottak.under18.Under18Journalføring
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.kontrakt.steg.StegType
import no.nav.aap.unleash.PostmottakFeature
import no.nav.aap.unleash.UnleashGateway
import org.slf4j.LoggerFactory

class AvklarSakSteg(
    private val saksnummerRepository: SaksnummerRepository,
    private val journalpostRepository: JournalpostRepository,
    private val behandlingsflytClient: BehandlingsflytGateway,
    private val avklarTemaRepository: AvklarTemaRepository,
    private val avklaringsbehovRepository: AvklaringsbehovRepository,
    private val avklaringsbehovService: AvklaringsbehovService,
    private val unleashGateway: UnleashGateway,
    private val under18Journalføring: Under18Journalføring,
) : BehandlingSteg {
    private val log = LoggerFactory.getLogger(javaClass)

    companion object : FlytSteg {
        override fun konstruer(
            repositoryProvider: RepositoryProvider,
            gatewayProvider: GatewayProvider
        ): BehandlingSteg {
            return AvklarSakSteg(
                repositoryProvider.provide(SaksnummerRepository::class),
                repositoryProvider.provide(JournalpostRepository::class),
                gatewayProvider.provide(BehandlingsflytGateway::class),
                repositoryProvider.provide(AvklarTemaRepository::class),
                repositoryProvider.provide(AvklaringsbehovRepository::class),
                AvklaringsbehovService(repositoryProvider),
                gatewayProvider.provide(UnleashGateway::class),
                Under18Journalføring.konstruer(repositoryProvider, gatewayProvider)
            )
        }

        override fun type(): StegType {
            return StegType.AVKLAR_SAK
        }

    }

    override fun utfør(kontekst: FlytKontekst): StegResultat {
        /* 
         * TODO: Når vi skal tillate at person kan ha Arena-historikk må vi avklare manuelt dersom det finnes sak både i Arena og Kelvin. 
         * Må da lagre ned fagsystem i saksvurdering. Hvis fagsystem er Arena: opprett en jobb for ArenaVideresending,
         * og no-op resten av denne journalføringsflyten basert på fagsystem
         */
        val journalpost =
            requireNotNull(journalpostRepository.hentHvisEksisterer(kontekst.behandlingId)) { "Journalpost mangler i AvklarSakSteg." }
        val temavurdering = avklarTemaRepository.hentTemaAvklaring(kontekst.behandlingId)

        if (skalHoppeOverSteg(journalpost, avklartTema(journalpost, temavurdering))) return Fullført

        val behovForVurdering = utledBehov(
            kontekst, journalpost, temavurdering, saksbehandlerHarVurdert = harSaksbehandlerVurdert(kontekst.behandlingId)
        )
        val harGyldigVurdering = saksnummerRepository.hentSakVurdering(kontekst.behandlingId)?.erGyldig() == true

        avklaringsbehovService.oppdaterAvklaringsbehov(
            definisjon = Definisjon.AVKLAR_SAK,
            vedtakBehøverVurdering = { behovForVurdering is BehovForVurdering.Manuell },
            erTilstrekkeligVurdert = { harGyldigVurdering },
            kontekst = kontekst,
        )
        if (behovForVurdering is BehovForVurdering.Automatisk) {
            saksnummerRepository.lagreSakVurdering(kontekst.behandlingId, behovForVurdering.vurdering)
        }

        return Fullført
    }

    private fun avklartTema(journalpost: Journalpost, temavurdering: TemaVurdering?): Tema =
        temavurdering?.tema ?: Tema.fraString(journalpost.tema)

    private fun skalHoppeOverSteg(journalpost: Journalpost, tema: Tema): Boolean = when {
        journalpost.erUgyldig() -> true

        journalpost.status == Journalstatus.JOURNALFOERT && journalpost.fagsystem != Fagsystem.KELVIN.name -> {
            log.info("Journalposten har blitt journalført utenfor Kelvin. Fagsystem: ${journalpost.fagsystem}.")
            true
        }

        else -> !tema.journalføresIPostmottak()
    }

    private fun harSaksbehandlerVurdert(behandlingId: BehandlingId): Boolean =
        avklaringsbehovRepository.hentAvklaringsbehovene(behandlingId)
            .hentBehovForDefinisjon(Definisjon.AVKLAR_SAK)?.harAvsluttetStatusIHistorikken() == true

    private sealed interface BehovForVurdering {
        object Manuell : BehovForVurdering
        class Automatisk(val vurdering: Saksvurdering) : BehovForVurdering
    }

    /**
     * Avgjør om saken må avklares av saksbehandler, eller kan avklares maskinelt. Lagrer ingenting selv.
     * Automatisk avklaring regnes ut på nytt hver gang steget kjører, men en vurdering fra saksbehandler gjelder alltid.
     * Rekkefølgen på grenene er viktig: den første som passer vinner.
     */
    private fun utledBehov(
        kontekst: FlytKontekst,
        journalpost: Journalpost,
        temavurdering: TemaVurdering?,
        saksbehandlerHarVurdert: Boolean,
    ): BehovForVurdering {
        val behandlingId = kontekst.behandlingId
        val tillaterAutomatiskLegeerklæring by lazy { tillaterAutomatiskLegeerklæring(kontekst) }
        val eksisterendeKelvinSaker = saksnummerRepository.hentKelvinSaker(behandlingId)
        val automatiskKlageJournalføring = unleashGateway.isEnabled(PostmottakFeature.AutomatiskKlageJournalforing)

        return when {
            avklartTema(journalpost, temavurdering) == Tema.OPP ->
                BehovForVurdering.Automatisk(Saksvurdering(saksnummer = null, generellSak = true))

            journalpost.status == Journalstatus.JOURNALFOERT -> {
                log.info("Journalpost har alt blitt journalført på Kelvin-sak. Setter saksavklaring tilsvarende journalpost")
                BehovForVurdering.Automatisk(Saksvurdering(saksnummer = journalpost.saksnummer))
            }

            saksbehandlerHarVurdert -> BehovForVurdering.Manuell

            unleashGateway.isEnabled(PostmottakFeature.AutomatiskJournalforingSoknadUtland) && journalpost.erSøknadOmAapIUtlandet() ->
                vurderBehovForVurderingForSøknadOmAapIUtlandet(behandlingId, journalpost, eksisterendeKelvinSaker)

            journalpost.erDigitalSøknad() || (journalpost.erDigitalLegeerklæring() && tillaterAutomatiskLegeerklæring) || journalpost.erDigitaltMeldekort() ->
                BehovForVurdering.Automatisk(finnEllerOpprettSak(journalpost))

            automatiskKlageJournalføring && journalpost.erKlage() && eksisterendeKelvinSaker.size == 1 ->
                BehovForVurdering.Automatisk(
                    Saksvurdering(saksnummer = eksisterendeKelvinSaker.single().saksnummer, opprettetNy = false)
                )

            temavurdering?.skalTilAap == true && temavurdering.tema == Tema.AAP &&
                    under18Journalføring.under18VedBekreftetAap(journalpost, eksisterendeKelvinSaker.isNotEmpty()) != null ->
                BehovForVurdering.Automatisk(Saksvurdering(generellSak = true, under18 = true))

            else -> BehovForVurdering.Manuell
        }
    }

    private fun tillaterAutomatiskLegeerklæring(kontekst: FlytKontekst): Boolean {
        val kelvinSaker = saksnummerRepository.hentKelvinSaker(kontekst.behandlingId)
        return kelvinSaker.tillaterAutomatiskBehandlingAvLegeerklæring()
    }

    /** Spør behandlingsflyt hver gang. Kallet er idempotent, men dette er den eneste ekstern handlingen i vurderingen. */
    private fun finnEllerOpprettSak(journalpost: Journalpost): Saksvurdering {
        val saksnummer = behandlingsflytClient.finnEllerOpprettSak(
            Ident(journalpost.person.aktivIdent().identifikator),
            journalpost.mottattDato
        ).saksnummer
        return Saksvurdering(saksnummer, false)
    }

    private fun vurderBehovForVurderingForSøknadOmAapIUtlandet(
        behandlingId: BehandlingId,
        journalpost: Journalpost,
        kelvinSaker: List<Saksinfo>,
    ): BehovForVurdering {
        val sakerSomIkkeErTrukket = kelvinSaker.filter { it.resultat != ResultatKode.TRUKKET }
        if (sakerSomIkkeErTrukket.size > 1) {
            error(
                "Fant ${sakerSomIkkeErTrukket.size} Kelvin-saker som ikke er trukket for søknad om AAP i utlandet. " +
                        "JournalpostId ${journalpost.journalpostId}, behandlingId $behandlingId."
            )
        }
        val sak = sakerSomIkkeErTrukket.singleOrNull() ?: return BehovForVurdering.Manuell

        return BehovForVurdering.Automatisk(Saksvurdering(saksnummer = sak.saksnummer, opprettetNy = false))
    }
}
