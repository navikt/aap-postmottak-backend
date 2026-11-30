package no.nav.aap.postmottak.test.inmemoryrepo

import no.nav.aap.postmottak.faktagrunnlag.register.PersonRepository
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Person
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

object InMemoryPersonRepository : PersonRepository {
    private val nesteId = AtomicLong(10_000)
    private val personer = ConcurrentHashMap<Long, Person>()

    override fun finnEllerOpprett(identer: List<Ident>): Person = synchronized(personer) {
        personer.values.singleOrNull { person -> identer.any(person::er) } ?: Person(
            nesteId.incrementAndGet(), UUID.randomUUID(), identer.toList()
        ).also { personer[it.id] = it }
    }

    override fun oppdater(person: Person, identer: List<Ident>) {
        personer[person.id] = Person(person.id, person.identifikator, identer.toList())
    }

    override fun hent(identifikator: UUID) = personer.values.single { it.identifikator == identifikator }
    override fun hent(personId: Long) = personer.getValue(personId)
    override fun finn(ident: Ident) = personer.values.singleOrNull { it.er(ident) }
}
