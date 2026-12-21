package no.nav.aap.postmottak.test.inmemoryrepo

import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandling
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingRepository
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandlingsreferanse
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingsreferansePathParam
import no.nav.aap.postmottak.journalpostogbehandling.behandling.StegTilstand
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Person
import no.nav.aap.postmottak.kontrakt.behandling.Status
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.collections.all
import kotlin.collections.orEmpty
import kotlin.collections.plus
import kotlin.collections.set

object InMemoryBehandlingRepository : BehandlingRepository {
    private val nesteId = AtomicLong(10_000)
    private val behandlinger = ConcurrentHashMap<BehandlingId, Behandling>()
    private val memoryStegHistorikk = HashMap<BehandlingId, List<StegTilstand>>()
    private val lock = Any()

    override fun opprettBehandling(journalpostId: JournalpostId, typeBehandling: TypeBehandling): BehandlingId {
        val id = BehandlingId(nesteId.incrementAndGet())
        behandlinger[id] = Behandling(
            id = id,
            journalpostId = journalpostId,
            opprettetTidspunkt = LocalDateTime.now(),
            referanse = BehandlingsreferansePathParam(UUID.randomUUID()),
            typeBehandling = typeBehandling,
        )
        return id
    }

    override fun hent(behandlingId: BehandlingId) = behandlinger.getValue(behandlingId)
    override fun hent(referanse: Behandlingsreferanse) =
        behandlinger.values.single { it.referanse.referanse == referanse.referanse }

    override fun hentAlleBehandlingerForJournalpost(journalpostId: JournalpostId) =
        behandlinger.values.filter { it.journalpostId == journalpostId }

    override fun hentSisteBehandling(journalpostId: JournalpostId) =
        hentAlleBehandlingerForJournalpost(journalpostId).maxBy { it.opprettetTidspunkt }

    override fun hentÅpenJournalføringsbehandling(journalpostId: JournalpostId) =
        hentAlleBehandlingerForJournalpost(journalpostId).singleOrNull {
            it.typeBehandling == TypeBehandling.Journalføring && it.status() in setOf(Status.OPPRETTET, Status.UTREDES)
        }

    override fun hentÅpenUnder18Behandling(personId: Long, forOppdatering: Boolean): BehandlingId? =
        error("Personkobling støttes ikke")

    override fun hentBehandlingerForPerson(person: Person): List<Behandling> = error("Personkobling støttes ikke")
    override fun markerSavepoint() = Unit
    override fun oppdaterBehandlingStatus(behandlingId: BehandlingId, status: Status) =
        error("Statusoppdatering støttes ikke")

    override fun loggBesøktSteg(behandlingId: BehandlingId, tilstand: StegTilstand) {
        hent(behandlingId).visit(tilstand)
    }


    override fun leggTilNyttAktivtSteg(
        behandlingId: BehandlingId,
        tilstand: StegTilstand
    ) {
        synchronized(lock) {
            val stegHistorikk = memoryStegHistorikk[behandlingId].orEmpty()
            check(stegHistorikk.all { it <= tilstand })
            memoryStegHistorikk[behandlingId] = stegHistorikk.plus(tilstand).sorted()
        }
    }
}
