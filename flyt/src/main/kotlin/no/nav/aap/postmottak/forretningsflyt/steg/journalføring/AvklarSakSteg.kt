package no.nav.aap.postmottak.forretningsflyt.steg.journalføring

import no.nav.aap.behandlingsflyt.kontrakt.statistikk.ResultatKode
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.lookup.repository.RepositoryProvider
import no.nav.aap.postmottak.avklaringsbehov.AvklaringsbehovRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksinfo
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.tillaterAutomatiskBehandlingAvLegeerklæring
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.AvklarTemaRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.Tema
import no.nav.aap.postmottak.flyt.steg.BehandlingSteg
import no.nav.aap.postmottak.flyt.steg.FantAvklaringsbehov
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

        if (journalpost.erUgyldig()) return Fullført

        if (journalpost.status == Journalstatus.JOURNALFOERT && journalpost.fagsystem != Fagsystem.KELVIN.name) {
            log.info("Journalposten har blitt journalført utenfor Kelvin. Fagsystem: ${journalpost.fagsystem}.")
            return Fullført
        }
        val temavurdering =
            avklarTemaRepository.hentTemaAvklaring(kontekst.behandlingId)

        val tema = temavurdering?.tema ?: Tema.fraString(journalpost.tema)

        if (!tema.journalføresIPostmottak()) {
            return Fullført
        } else if (tema == Tema.OPP) {
            avklarGenerellSakMaskinelt(kontekst.behandlingId)
            return Fullført
        } else if (journalpost.status == Journalstatus.JOURNALFOERT) {
            if (journalpost.fagsystem != Fagsystem.KELVIN.name) {
                log.info("Journalpost ${journalpost.journalpostId} har blitt journalført på annet fagsystem, går videre til neste steg.")
                return Fullført
            }
            log.info("Journalpost har alt blitt journalført på Kelvin-sak. Setter saksavklaring tilsvarende journalpost")
            saksnummerRepository.lagreSakVurdering(
                kontekst.behandlingId,
                Saksvurdering(saksnummer = journalpost.saksnummer)
            )
            return Fullført
        }

        val saksnummerVurdering = saksnummerRepository.hentSakVurdering(kontekst.behandlingId)
        val tillaterAutomatiskLegeerklæring by lazy { tillaterAutomatiskLegeerklæring(kontekst) }
        val eksisterendeKelvinSaker = saksnummerRepository.hentKelvinSaker(kontekst.behandlingId)
        val automatiskKlageJournalføring = unleashGateway.isEnabled(PostmottakFeature.AutomatiskKlageJournalforing)

        return if (unleashGateway.isEnabled(PostmottakFeature.AutomatiskJournalforingSoknadUtland) && journalpost.erSøknadOmAapIUtlandet()) {
            avklarSakForSøknadOmAapIUtlandet(kontekst.behandlingId, journalpost, eksisterendeKelvinSaker, saksnummerVurdering)
        } else if (journalpost.erDigitalSøknad() || (journalpost.erDigitalLegeerklæring() && tillaterAutomatiskLegeerklæring) || journalpost.erDigitaltMeldekort()) {
            avklarFagSakMaskinelt(kontekst.behandlingId, journalpost)
            Fullført
        } else if (automatiskKlageJournalføring && journalpost.erKlage() && eksisterendeKelvinSaker.size == 1) {
            saksnummerRepository.lagreSakVurdering(
                kontekst.behandlingId,
                Saksvurdering(saksnummer = eksisterendeKelvinSaker.single().saksnummer, opprettetNy = false)
            )
            Fullført
        } else if (saksnummerVurdering?.avsenderMottaker?.harUgyldigOrgnummer() == true) {
            log.info("Eksisterende saksvurdering har ugyldig orgnummer for avsender, ber om ny avklaring.")
            FantAvklaringsbehov(Definisjon.AVKLAR_SAK)
        } else if (saksnummerVurdering?.avsenderMottaker?.harUgyldigFnr() == true) {
            log.info("Eksisterende saksvurdering har ugyldig fødselsnummer for avsender, ber om ny avklaring.")
            FantAvklaringsbehov(Definisjon.AVKLAR_SAK)
        } else if (saksnummerVurdering != null) {
            Fullført
        } else if (temavurdering?.skalTilAap == true && temavurdering.tema == Tema.AAP &&
            under18Journalføring.under18VedBekreftetAap(journalpost, eksisterendeKelvinSaker.isNotEmpty()) != null
        ) {
            saksnummerRepository.lagreSakVurdering(kontekst.behandlingId, Saksvurdering(generellSak = true, under18 = true))
            Fullført
        } else {
            FantAvklaringsbehov(Definisjon.AVKLAR_SAK)
        }
    }

    private fun tillaterAutomatiskLegeerklæring(kontekst: FlytKontekst): Boolean {
        val kelvinSaker = saksnummerRepository.hentKelvinSaker(kontekst.behandlingId)
        return kelvinSaker.tillaterAutomatiskBehandlingAvLegeerklæring()
    }

    private fun avklarFagSakMaskinelt(behandlingId: BehandlingId, journalpost: Journalpost) {
        val saksnummer = behandlingsflytClient.finnEllerOpprettSak(
            Ident(journalpost.person.aktivIdent().identifikator),
            journalpost.mottattDato
        ).saksnummer
        saksnummerRepository.lagreSakVurdering(behandlingId, Saksvurdering(saksnummer, false))
    }

    private fun avklarSakForSøknadOmAapIUtlandet(
        behandlingId: BehandlingId,
        journalpost: Journalpost,
        kelvinSaker: List<Saksinfo>,
        eksisterendeVurdering: Saksvurdering?
    ): StegResultat {
        if (eksisterendeVurdering != null) return Fullført

        val sakerSomIkkeErTrukket = kelvinSaker.filter { it.resultat != ResultatKode.TRUKKET }
        if (sakerSomIkkeErTrukket.size > 1) {
            error(
                "Fant ${sakerSomIkkeErTrukket.size} Kelvin-saker som ikke er trukket for søknad om AAP i utlandet. " +
                        "JournalpostId ${journalpost.journalpostId}, behandlingId $behandlingId."
            )
        }
        val sak = sakerSomIkkeErTrukket.singleOrNull()

        return if (sak == null) {
            FantAvklaringsbehov(Definisjon.AVKLAR_SAK)
        } else {
            saksnummerRepository.lagreSakVurdering(
                behandlingId,
                Saksvurdering(saksnummer = sak.saksnummer, opprettetNy = false)
            )
            avklaringsbehovRepository.hentAvklaringsbehovene(behandlingId).avbrytForSteg(StegType.AVKLAR_SAK)
            Fullført
        }
    }

    private fun avklarGenerellSakMaskinelt(behandlingId: BehandlingId) {
        saksnummerRepository.lagreSakVurdering(behandlingId, Saksvurdering(saksnummer = null, generellSak = true))
    }
}
