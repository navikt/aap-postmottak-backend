package no.nav.aap.postmottak.forretningsflyt.steg.fordeling

import kotlinx.coroutines.runBlocking
import no.nav.aap.fordeler.FordelerRegelService
import no.nav.aap.fordeler.FordelerService
import no.nav.aap.fordeler.InnkommendeJournalpost
import no.nav.aap.fordeler.InnkommendeJournalpostRepository
import no.nav.aap.fordeler.Regelresultat
import no.nav.aap.fordeler.arena.AapSystem
import no.nav.aap.fordeler.arena.ArenaService
import no.nav.aap.fordeler.arena.ArenaService.OppbruktRettighetResultat
import no.nav.aap.fordeler.arena.ArenaService.OppbruktRettighetResultat.HarIkkeOppbruktRettighet.IkkeRelevantSøknad
import no.nav.aap.fordeler.arena.AvklarFordelingRepository
import no.nav.aap.fordeler.arena.AvklarFordelingVurdering
import no.nav.aap.fordeler.regler.RegelInput
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.lookup.repository.RepositoryProvider
import no.nav.aap.postmottak.PrometheusProvider.Companion.prometheus
import no.nav.aap.postmottak.SYSTEMBRUKER
import no.nav.aap.postmottak.avvikISøknadsfordeling
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostService
import no.nav.aap.postmottak.flyt.steg.BehandlingSteg
import no.nav.aap.postmottak.flyt.steg.FlytSteg
import no.nav.aap.postmottak.flyt.steg.Fullført
import no.nav.aap.postmottak.flyt.steg.StegResultat
import no.nav.aap.postmottak.gateway.BrukerIdType
import no.nav.aap.postmottak.gateway.SafJournalpost
import no.nav.aap.postmottak.gateway.hoveddokument
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.kontrakt.steg.StegType
import no.nav.aap.postmottak.nySøknadsfordeling
import no.nav.aap.postmottak.tellOppbruktRettighetResultat
import no.nav.aap.unleash.PostmottakFeature
import no.nav.aap.unleash.UnleashGateway
import org.slf4j.LoggerFactory
import java.time.LocalDateTime


class AvklarFordelingSteg(
    private val regelService: FordelerRegelService,
    private val journalpostService: JournalpostService,
    private val avklarFordelingRepository: AvklarFordelingRepository,
    private val innkommendeJournalpostRepository: InnkommendeJournalpostRepository,
    private val arenaService: ArenaService,
    private val unleashGateway: UnleashGateway,
    private val fordelerService: FordelerService
) : BehandlingSteg {
    private val log = LoggerFactory.getLogger(javaClass)
    private val secureLog = LoggerFactory.getLogger("team-logs")


    companion object : FlytSteg {
        override fun konstruer(
            repositoryProvider: RepositoryProvider,
            gatewayProvider: GatewayProvider
        ): BehandlingSteg {
            return AvklarFordelingSteg(
                FordelerRegelService(repositoryProvider, gatewayProvider),
                JournalpostService.konstruer(repositoryProvider, gatewayProvider),
                repositoryProvider.provide(),
                repositoryProvider.provide(),
                ArenaService(gatewayProvider),
                gatewayProvider.provide(UnleashGateway::class),
                FordelerService(repositoryProvider, gatewayProvider),
            )
        }

        override fun type(): StegType {
            return StegType.AVKLAR_FORDELING
        }
    }

    override fun utfør(kontekst: FlytKontekst): StegResultat {
        val vurdering = avklarFordelingRepository.hentVurderingHvisEksisterer(kontekst.behandlingId)
        if (vurdering != null) {
            return Fullført
        }

        val innkommendeJournalpost = innkommendeJournalpostRepository.hentHvisEksisterer(kontekst.journalpostId)
        val safJournalpost = journalpostService.hentSafJournalpost(kontekst.journalpostId)

        if (innkommendeJournalpost == null) {
            // Innkommende journalpost lagres ikke for journalposter med orgnr som bruker. Eldre
            // fordelingsbehandlinger kan derfor stå her uten innkommende journalpost, og skal ignoreres.
            require(safJournalpost.bruker?.type == BrukerIdType.ORGNR) {
                "Journalposten skal allerede være lagret før dette steget kjører, men fant ikke innkommendeJournalpost for ${kontekst.journalpostId}"
            }
            log.info("Journalpost med id=${kontekst.journalpostId} er ikke lagret som innkommende journalpost: journalposten skal ignoreres siden den er knyttet til orgnummer. Behandler ikke videre.")
            avklarFordelingRepository.lagreVurdering(
                kontekst.behandlingId,
                AvklarFordelingVurdering(
                    system = AapSystem.IGNORERT,
                    vurdertAv = SYSTEMBRUKER.ident,
                    vurdertTidspunkt = LocalDateTime.now(),
                    kommentar = "Automatisk vurdert fordeling"
                )
            )
            return Fullført
        }

        val regelresultat = vurderFordelingRegler(kontekst, innkommendeJournalpost)

        val oppbruktRettighetResultat = erRettighetOppbruktIArena(safJournalpost, kontekst)
        if (erSøknad(safJournalpost)) {

            val totalVurdering = regelresultat.skalTilKelvin() || oppbruktRettighetResultat.skalTilKelvin()

            val logValues: Map<String, String> = mapOf(
                "gammeltRegelsettSkalTilKelvin" to regelresultat.skalTilKelvin().toString(),
                "totalRegelvurderingHvisAktivertToggle" to totalVurdering.toString(),
                "oppbruktRettighetResultat" to oppbruktRettighetResultat.toString(),
                "featureToggleTilstand" to unleashGateway.isEnabled(PostmottakFeature.KantTilKantV1).toString(),
                "journalpostId" to innkommendeJournalpost.journalpostId.toString(),
            )

            log.atInfo()
                .setMessage("Evaluering av fordeling Kelvin/arena: {}")
                .addArgument(logValues)
                .apply { logValues.forEach { (k, v) -> addKeyValue(k, v) } }
                .log()

            prometheus.tellOppbruktRettighetResultat(oppbruktRettighetResultat, regelresultat).increment()
        }

        // Feiler hardt hvis Arena ikke svarer, slik at jobben prøves på nytt i stedet for å rute feil
        val kantIKantSakSomSkalTilKelvin =
            if (unleashGateway.isEnabled(PostmottakFeature.KantTilKantV1)) {
                oppbruktRettighetResultat.skalTilKelvin()
            } else {
                false
            }

        val system = if (regelresultat.skalTilKelvin() || kantIKantSakSomSkalTilKelvin) {
            AapSystem.KELVIN
        } else {
            AapSystem.ARENA
        }

        val nyFordeling = if (erSøknad(safJournalpost)) {
            try {
                runBlocking { fordelerService.utledFordelingForSøknad(kontekst.journalpostId) }
            } catch (e: Exception) {
                log.error("Feil ved kjøring av ny fordelingsflyt for journalpost ${kontekst.journalpostId} av type ${e.javaClass.simpleName}. Sjekk sikker logg for stacktrace.")
                secureLog.error("Feil ved kjøring av ny fordelingsflyt for journalpost ${kontekst.journalpostId}", e)
                null
            }
        } else {
            null
        }

        avklarFordelingRepository.lagreVurdering(
            kontekst.behandlingId,
            AvklarFordelingVurdering(
                system = system,
                vurdertAv = SYSTEMBRUKER.ident,
                vurdertTidspunkt = LocalDateTime.now(),
                kommentar = "Automatisk vurdert fordeling"
            )
        )
        if (nyFordeling != null) {
            prometheus.nySøknadsfordeling(nyFordeling).increment()
            if (system != nyFordeling.system) {
                prometheus.avvikISøknadsfordeling(system, nyFordeling.system).increment()
                log.info(
                    "Ulikt fordelingsresultat i ny og gammel flyt for journalpost {}: gammelt system={}, nytt system={}, årsak={}",
                    kontekst.journalpostId, system, nyFordeling.system, nyFordeling.årsak
                )
            }
        }
        return Fullført
    }

    private fun erSøknad(safJournalpost: SafJournalpost): Boolean {
        val brevkode = safJournalpost.hoveddokument()?.brevkode
        return brevkode == Brevkoder.SØKNAD.kode
    }

    private fun erRettighetOppbruktIArena(
        safJournalpost: SafJournalpost,
        kontekst: FlytKontekst
    ): OppbruktRettighetResultat {
        if (!erSøknad(safJournalpost)) {
            return IkkeRelevantSøknad
        }

        val journalpost = journalpostService.tilJournalpostMedDokumentTitler(safJournalpost)
        val oppbruktRettighetResultat = runBlocking {
            arenaService.harOppbruktRettighet(
                søker = journalpost.person,
                mottattDato = journalpost.mottattDato,
                journalpostId = kontekst.journalpostId.referanse
            )
        }

        return oppbruktRettighetResultat
    }

    private fun vurderFordelingRegler(
        kontekst: FlytKontekst,
        innkommendeJournalpost: InnkommendeJournalpost
    ): Regelresultat {
        if (innkommendeJournalpost.regelresultat != null) {
            log.info("Journalposten med ID (${kontekst.journalpostId}) har allerede blitt evaluert - behandler ikke videre")
            return innkommendeJournalpost.regelresultat
        }

        val safJournalpost = journalpostService.hentSafJournalpost(kontekst.journalpostId)
        val journalpost = journalpostService.tilJournalpostMedDokumentTitler(safJournalpost)

        val res = regelService.evaluer(
            RegelInput(
                safJournalpost.journalpostId,
                journalpost.person,
                journalpost.hoveddokumentbrevkode,
                journalpost.mottattDato
            )
        )

        innkommendeJournalpostRepository.update(innkommendeJournalpost.copy(regelresultat = res))
        log.info("Evaluerte journalpost med ID ${journalpost.journalpostId}. Brevkode: ${journalpost.hoveddokumentbrevkode}. Fordeles til: ${res.systemNavn}")
        return res
    }
}
