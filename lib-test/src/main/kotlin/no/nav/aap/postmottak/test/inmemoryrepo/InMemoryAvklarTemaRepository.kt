package no.nav.aap.postmottak.test.inmemoryrepo

import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.AvklarTemaRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.Tema
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.tema.TemaVurdering
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import java.util.concurrent.ConcurrentHashMap

object InMemoryAvklarTemaRepository : AvklarTemaRepository {
    private val vurderinger = ConcurrentHashMap<BehandlingId, TemaVurdering>()

    override fun lagreTemaAvklaring(behandlingId: BehandlingId, vurdering: Boolean, tema: Tema) {
        vurderinger[behandlingId] = TemaVurdering(vurdering, tema)
    }

    override fun hentTemaAvklaring(behandlingId: BehandlingId) = vurderinger[behandlingId]
}
