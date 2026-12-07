package no.nav.aap.postmottak.test.inmemoryrepo

import no.nav.aap.komponenter.repository.RepositoryRegistry
import no.nav.aap.postmottak.test.MockConnection
import no.nav.aap.postmottak.test.fakes.InMemoryAvklaringsbehovRepository
import no.nav.aap.postmottak.test.fakes.InMemoryUnder18Repository

val inMemoryRepositoryRegistry = RepositoryRegistry()
    .register<InMemoryAvklaringsbehovRepository>()
    .register<InMemoryAvklarTemaRepository>()
    .register<InMemoryBehandlingRepository>()
    .register<InMemoryFlytJobbRepository>()
    .register<InMemoryJournalpostRepository>()
    .register<InMemoryPersonRepository>()
    .register<InMemorySaksnummerRepository>()
    .register<InMemoryUnder18Repository>()

val inMemoryRepositoryProvider = inMemoryRepositoryRegistry.provider(MockConnection().toDBConnection())
