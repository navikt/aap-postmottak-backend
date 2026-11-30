package no.nav.aap.postmottak.test.inmemoryrepo

import no.nav.aap.motor.FlytJobbRepository
import no.nav.aap.motor.JobbInput
import no.nav.aap.motor.JobbInputMedHistorikk
import java.util.concurrent.CopyOnWriteArrayList

object InMemoryFlytJobbRepository : FlytJobbRepository {
    private val jobber = CopyOnWriteArrayList<JobbInput>()

    override fun leggTil(jobbInput: JobbInput) {
        jobber.add(jobbInput)
    }

    override fun hentJobberForBehandling(id: Long) = jobber.filter { it.behandlingId() == id }
    override fun hentJobberForSak(id: Long) = jobber.filter { it.sakId() == id }
    override fun hentFeilmeldingForOppgave(id: Long): String = error("Jobbhistorikk støttes ikke")
    override fun hentJobberMedHistorikkForSak(sakid: Long): List<JobbInputMedHistorikk> =
        error("Jobbhistorikk støttes ikke")
}
