package no.nav.aap.postmottak.test.inmemoryrepo

import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.JournalpostRepository
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandlingsreferanse
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Journalpost
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import java.util.concurrent.ConcurrentHashMap

object InMemoryJournalpostRepository : JournalpostRepository {
    private val behandlinger = InMemoryBehandlingRepository
    private val journalposter = ConcurrentHashMap<JournalpostId, Journalpost>()

    override fun hentHvisEksisterer(behandlingId: BehandlingId) =
        hentHvisEksisterer(behandlinger.hent(behandlingId).journalpostId)

    override fun hentHvisEksisterer(behandlingsreferanse: Behandlingsreferanse) =
        hentHvisEksisterer(behandlinger.hent(behandlingsreferanse).journalpostId)

    override fun hentHvisEksisterer(journalpostId: JournalpostId) = journalposter[journalpostId]
    override fun lagre(journalpost: Journalpost) {
        journalposter[journalpost.journalpostId] = journalpost
    }
}
