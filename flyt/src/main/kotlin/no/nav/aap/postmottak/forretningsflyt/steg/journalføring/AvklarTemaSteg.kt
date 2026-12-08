package no.nav.aap.postmottak.forretningsflyt.steg.journalføring

import no.nav.aap.behandlingsflyt.kontrakt.statistikk.ResultatKode
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.komponenter.httpklient.httpclient.error.BadRequestHttpResponsException
import no.nav.aap.lookup.repository.RepositoryProvider
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovService
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.AvklarTemaRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.Tema
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.TemaVurdering
import no.nav.aap.postmottak.flyt.steg.BehandlingSteg
import no.nav.aap.postmottak.flyt.steg.FlytSteg
import no.nav.aap.postmottak.flyt.steg.Fullført
import no.nav.aap.postmottak.flyt.steg.StegResultat
import no.nav.aap.postmottak.gateway.Fagsystem
import no.nav.aap.postmottak.gateway.GosysOppgaveGateway
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.journalpostogbehandling.flyt.FlytKontekst
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Journalpost
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.kontrakt.steg.StegType
import no.nav.aap.unleash.PostmottakFeature
import no.nav.aap.unleash.UnleashGateway
import org.slf4j.LoggerFactory

class AvklarTemaSteg(
    private val journalpostRepository: JournalpostRepository,
    private val avklarTemaRepository: AvklarTemaRepository,
    private val gosysOppgaveGateway: GosysOppgaveGateway,
    private val saksnummerRepository: SaksnummerRepository,
    private val avklaringsbehovService: AvklaringsbehovService,
    private val unleashGateway: UnleashGateway,
) : BehandlingSteg {
    private val log = LoggerFactory.getLogger(javaClass)

    companion object : FlytSteg {
        override fun konstruer(
            repositoryProvider: RepositoryProvider,
            gatewayProvider: GatewayProvider
        ): BehandlingSteg {
            return AvklarTemaSteg(
                repositoryProvider.provide(),
                repositoryProvider.provide(),
                gatewayProvider.provide(),
                repositoryProvider.provide(),
                AvklaringsbehovService(repositoryProvider),
                gatewayProvider.provide(),
            )
        }

        override fun type(): StegType {
            return StegType.AVKLAR_TEMA
        }
    }

    override fun utfør(kontekst: FlytKontekst): StegResultat {
        val temavurdering = avklarTemaRepository.hentTemaAvklaring(kontekst.behandlingId)

        val journalpost =
            requireNotNull(journalpostRepository.hentHvisEksisterer(kontekst.behandlingId))
            { "Journalpost for behandling ${kontekst.behandlingId} mangler i AvklarTemaSteg" }

        avklaringsbehovService.oppdaterAvklaringsbehov(
            definisjon = Definisjon.AVKLAR_TEMA,
            vedtakBehøverVurdering = {
                when {
                    journalpost.erUgyldig() -> false
                    kanAvklareMaskinelt(journalpost) -> false
                    journalpost.status == Journalstatus.JOURNALFOERT -> false
                    else -> true
                }
            },
            erTilstrekkeligVurdert = {
                when {
                    temavurdering != null && venterPåBehandlingIGosys(journalpost, temavurdering) ->
                        unleashGateway.isEnabled(PostmottakFeature.PostmottakVelgTema)
                    temavurdering != null && erFerdigBehandletIGosys(journalpost, temavurdering) -> true
                    else -> true
                }
            },
            kontekst = kontekst
        )

        if (journalpost.erUgyldig()) return Fullført

        // Hvis journalposten journalføres på Tema AAP *utenfor* Kelvin, short circuit.
        if (journalpost.status == Journalstatus.JOURNALFOERT) {
            log.info("Journalpost har allerede blitt journalført på tema AAP. Fagsystem: ${journalpost.fagsystem}.")
            if (journalpost.fagsystem == Fagsystem.KELVIN.name) {
                log.info("Journalposten har blitt journalført i Kelvin utenfor Kelvin.")
            }
            return Fullført
        }

        return if (temavurdering == null) {
            if (journalpost.tema != "AAP") {
                log.info("Journalposten med ID ${journalpost.journalpostId} har blitt endret utenfra. Tema er ikke AAP.")
                avklarTemaMaskinelt(kontekst.behandlingId, TemaVurdering(false, Tema.UKJENT))
                Fullført
            } else if (skalAvklaresMaskinelt(journalpost)) {
                avklarTemaMaskinelt(kontekst.behandlingId, journalpost)
                Fullført
            } else {
                log.info("Kunne ikke avklare tema maskinelt. Brevkoder: ${journalpost.dokumenter.map { it.brevkode }}. Hoveddokumentbrevkode: ${journalpost.hoveddokumentbrevkode}.")
                Fullført
            }
        } else {
            if (venterPåBehandlingIGosys(journalpost, temavurdering)) { // tema fortsatt AAP
                opprettGosysoppgave(journalpost)

                log.info("Venter fortsatt på behandling i Gosys.")
                Fullført
            } else if (erFerdigBehandletIGosys(journalpost, temavurdering)) {
                log.info("Journalpost med ID ${journalpost.journalpostId} har endret tema. Nytt tema er: ${journalpost.tema}")
                gosysOppgaveGateway.finnOppgaverForJournalpost(journalpost.journalpostId, tema = "AAP")
                    .forEach { gosysOppgaveGateway.ferdigstillOppgave(it) }
                Fullført
            } else Fullført
        }
    }

    private fun kanAvklareMaskinelt(journalpost: Journalpost): Boolean {
        return (journalpost.tema != "AAP") || skalAvklaresMaskinelt(journalpost)
    }

    private fun skalAvklaresMaskinelt(journalpost: Journalpost): Boolean {
        return journalpost.erDigitalLegeerklæring() ||
                journalpost.erDigitalSøknad() ||
                journalpost.erDigitaltMeldekort() ||
                erAutomatiskKlage(journalpost) ||
                skalSøknadOmAapIUtlandetAvklaresMaskinelt(journalpost)
    }

    private fun erAutomatiskKlage(journalpost: Journalpost): Boolean {
        return unleashGateway.isEnabled(PostmottakFeature.AutomatiskKlageJournalforing) && journalpost.erKlage()
    }

    private fun skalSøknadOmAapIUtlandetAvklaresMaskinelt(journalpost: Journalpost): Boolean {
        return unleashGateway.isEnabled(PostmottakFeature.AutomatiskJournalforingSoknadUtland) &&
                journalpost.erSøknadOmAapIUtlandet()
    }

    private fun venterPåBehandlingIGosys(journalpost: Journalpost, temavurdering: TemaVurdering): Boolean {
        return journalpost.tema == "AAP" && temavurdering.tema == Tema.UKJENT
    }

    private fun erFerdigBehandletIGosys(journalpost: Journalpost, temavurdering: TemaVurdering): Boolean {
        return journalpost.tema != "AAP" && temavurdering.tema == Tema.UKJENT
    }

    private fun avklarTemaMaskinelt(behandlingId: BehandlingId, journalpost: Journalpost) {
        if (journalpost.erDigitalLegeerklæring()) {
            if (skalLegeerklæringTilAap(behandlingId)) {
                log.info("Avklarer tema for legeerklæring ${journalpost.journalpostId} maskinelt - Legeerklæring skal til AAP.")
                avklarTemaMaskinelt(behandlingId, TemaVurdering(skalTilAap = true, Tema.AAP))
            } else {
                log.info("Avklarer tema for legeerklærling ${journalpost.journalpostId} maskinelt - Legeerklæring skal ikke til AAP")
                avklarTemaMaskinelt(behandlingId, TemaVurdering(skalTilAap = false, Tema.OPP))
            }
        } else if (journalpost.erDigitalSøknad()) {
            log.info("Avklarer søknad maskinelt, skal til AAP. JournalpostId ${journalpost.journalpostId}.")
            avklarTemaMaskinelt(behandlingId, TemaVurdering(skalTilAap = true, Tema.AAP))
        } else if (journalpost.erDigitaltMeldekort()) {
            log.info("Avklarer digital meldekort maskinelt. JournalpostId ${journalpost.journalpostId}.")
            avklarTemaMaskinelt(behandlingId, TemaVurdering(skalTilAap = true, Tema.AAP))
        } else if (erAutomatiskKlage(journalpost)) {
            log.info("Avklarer klage maskinelt, skal til AAP. JournalpostId ${journalpost.journalpostId}.")
            avklarTemaMaskinelt(behandlingId, TemaVurdering(skalTilAap = true, Tema.AAP))
        } else if (skalSøknadOmAapIUtlandetAvklaresMaskinelt(journalpost)) {
            log.info("Avklarer søknad om AAP under opphold i utlandet maskinelt, skal til AAP. JournalpostId ${journalpost.journalpostId}.")
            avklarTemaMaskinelt(behandlingId, TemaVurdering(skalTilAap = true, Tema.AAP))
        } else {
            error("Journalpost er ikke en digital søknad, legeerklæring, meldekort, klage eller søknad om AAP i utlandet. JournalpostId ${journalpost.journalpostId}.")
        }
    }

    private fun avklarTemaMaskinelt(behandlingId: BehandlingId, temavurdering: TemaVurdering) {
        avklarTemaRepository.lagreTemaAvklaring(behandlingId, temavurdering.skalTilAap, temavurdering.tema)
    }

    private fun skalLegeerklæringTilAap(behandlingId: BehandlingId): Boolean {
        val kelvinSaker = saksnummerRepository.hentKelvinSaker(behandlingId)
        // Legeerklæring skal til AAP hvis det finnes en sak som ikke er trukket på bruker
        return kelvinSaker.isNotEmpty() && kelvinSaker.any { it.resultat != ResultatKode.TRUKKET }
    }

    /**
     * Midlertidig hack for å få gjennom feilende jobber. Må gjøres inntil fag avklarer om vi skal få Norg2 til å gjøre
     * endringer på sin side for å sikre korrekt ruting til enhet i Gosys.
     **/
    private fun opprettGosysoppgave(journalpost: Journalpost) {
        val aktivIdent = journalpost.person.aktivIdent()
        try {
            gosysOppgaveGateway.opprettEndreTemaOppgaveHvisIkkeEksisterer(
                journalpost.journalpostId,
                aktivIdent.identifikator,
                journalpost.journalførendeEnhet
            )
        } catch (e: BadRequestHttpResponsException) {
            if (e.message?.contains("Fant ingen gyldig arbeidsfordeling") == true) {
                gosysOppgaveGateway.opprettEndreTemaOppgaveHvisIkkeEksisterer(
                    journalpostId = journalpost.journalpostId,
                    personident = aktivIdent.identifikator,
                    // Fallback til 0393 (NUFO) hvis journalførende enhet ikke finnes, for å unngå feil i Gosys.
                    journalførendeEnhet = "0393"
                )
            } else {
                log.warn("Feil ved opprettelse av oppgave i Gosys. ", e)
                throw e
            }
        }
    }
}
