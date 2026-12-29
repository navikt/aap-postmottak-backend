package no.nav.aap.postmottak.test.inmemoryrepo

import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.JournalpostPåSak
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksinfo
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.sistePerSaksnummer
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import java.util.concurrent.ConcurrentHashMap

object InMemorySaksnummerRepository : SaksnummerRepository {
    private val vurderinger = ConcurrentHashMap<BehandlingId, Saksvurdering>()
    private val kelvinSaker = ConcurrentHashMap<BehandlingId, List<Saksinfo>>()

    override fun lagreSakVurdering(behandlingId: BehandlingId, saksvurdering: Saksvurdering) {
        vurderinger[behandlingId] = saksvurdering
    }

    override fun hentSakVurdering(behandlingId: BehandlingId) = vurderinger[behandlingId]
    override fun hentKelvinSaker(behandlingId: BehandlingId) = kelvinSaker[behandlingId].orEmpty().sistePerSaksnummer()
    override fun lagreKelvinSak(behandlingId: BehandlingId, saksinfo: List<Saksinfo>) {
        kelvinSaker[behandlingId] = saksinfo.toList()
    }

    override fun hentSaksnummerForJournalpost(journalpostId: JournalpostId): String? =
        error("Journalpostkobling støttes ikke")

    override fun hentJournalposterForSak(saksnummer: String): List<JournalpostPåSak> =
        error("Journalpostkobling støttes ikke")

    override fun eksistererAvslagPåTidligereBehandling(behandlingId: BehandlingId): Boolean =
        error("Tidligere behandlinger støttes ikke")
}
