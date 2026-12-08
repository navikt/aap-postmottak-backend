package no.nav.aap.fordeler.arena

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import no.nav.aap.WithDependencies
import no.nav.aap.WithDependencies.Companion.repositoryRegistry
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.dbtest.TestDataSource
import no.nav.aap.komponenter.gateway.Factory
import no.nav.aap.motor.FlytJobbRepository
import no.nav.aap.motor.JobbInput
import no.nav.aap.motor.Motor
import no.nav.aap.motor.testutil.TestUtil
import no.nav.aap.postmottak.PrometheusProvider
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.steg.StegType
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.mottak.VurderRelevantDokumentForAAPJobbUtfører
import no.nav.aap.postmottak.prosessering.medJournalpostId
import no.nav.aap.postmottak.prosessering.ProsesseringsJobber
import no.nav.aap.postmottak.repository.avklaringsbehov.AvklaringsbehovRepositoryImpl
import no.nav.aap.postmottak.repository.behandling.BehandlingRepositoryImpl
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.FssOppgaver
import no.nav.aap.postmottak.test.fakes.TestJournalposter
import no.nav.aap.postmottak.test.modell.TestArenaSak
import no.nav.aap.postmottak.test.modell.TestArenaVedtak
import no.nav.aap.postmottak.test.modell.TestPersoner
import no.nav.aap.unleash.FeatureToggle
import no.nav.aap.unleash.UnleashGateway
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterAll
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.parallel.Execution
import org.junit.jupiter.api.parallel.ExecutionMode
import java.time.LocalDate


@Fakes
@Tag("db")
@Tag("flyt")
@Execution(ExecutionMode.SAME_THREAD)
class ArenaOppgaveFlytTest : WithDependencies {
    companion object {
        private val gatewayProvider = defaultGatewayProvider {
            register<FakeUnleashGateway>()
        }

        private lateinit var dataSource: TestDataSource
        private lateinit var motor: Motor
        private lateinit var util: TestUtil

        @JvmStatic
        @BeforeAll
        fun beforeAll() {
            PrometheusProvider.prometheus = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)

            dataSource = TestDataSource()
            motor = Motor(
                dataSource,
                2,
                repositoryRegistry = repositoryRegistry,
                gatewayProvider = gatewayProvider,
                jobber = ProsesseringsJobber.alle()
            )
            motor.start()

            util = TestUtil(dataSource, ProsesseringsJobber.alle().filter { it.cron != null }.map { it.type })
        }

        @JvmStatic
        @AfterAll
        fun afterAll() {
            motor.stop()
            dataSource.close()
        }

    }

    @Test
    fun `happycase for søknad, oppretter sak i arena og journalfører automatisk`() {
        val testPerson = TestPersoner.leggTil {
            aktivSakIArena = false
            harHistorikkIArena = true
        }

        val identifikator = testPerson.aktivIdent()
        val journalpostId = TestJournalposter.leggTil {
            person = testPerson
            digitalSøknad()
        }.journalpostId()

        val unleashGateway = gatewayProvider.provide(UnleashGateway::class) as FakeUnleashGateway

        unleashGateway.reset()

        startMottakAvJournalpost(journalpostId)

        util.ventPåSvar()

        assertThat(FssOppgaver.oppgaver[identifikator]).hasSize(1)
        assertThat(FssOppgaver.oppgaver[identifikator]!!.single().oppgaveType).isEqualTo(ArenaOppgaveType.STARTVEDTAK)
    }

    @Test
    fun `happycase for søknad oppretter sak i arena og journalfører automatisk`() {
        val testPerson = TestPersoner.leggTil {
            aktivSakIArena = true
            harHistorikkIArena = true
        }
        val identifikator = testPerson.aktivIdent()
        // STANDARD_ETTERSENDING sendes til OppprettOppgaveIArenaJobbUtfører, som alltid oppretter
        // en BEHENVPERSON-oppgave (i motsetning til digital søknad, som sjekker harAktivSak).
        val journalpostId = TestJournalposter.leggTil {
            person = testPerson
            brevkode = Brevkoder.STANDARD_ETTERSENDING
        }.journalpostId()

        val unleashGateway = gatewayProvider.provide(UnleashGateway::class) as FakeUnleashGateway

        unleashGateway.reset()

        startMottakAvJournalpost(journalpostId)
        util.ventPåSvar()

        assertThat(FssOppgaver.oppgaver[identifikator]).hasSize(1)
        assertThat(FssOppgaver.oppgaver[identifikator]!!.single().oppgaveType).isEqualTo(ArenaOppgaveType.BEHENVPERSON)
    }

    @Test
    fun `søknad som er kant-i-kant med Arena-sak fordeles automatisk uten avklaringsbehov`() {
        val testPerson = TestPersoner.leggTil {
            harHistorikkIArena = true
            arenaSak = TestArenaSak(
                sakId = 1234,
                saknummer = "2024-23456",
                sakStatus = "AKTIV",
                sakRegistrert = LocalDate.of(2024, 1, 1),
                sakAvsluttet = null,
                sisteVedtak = TestArenaVedtak(
                    vedtakId = 99,
                    aktfaseKode = "AKT",
                    vedtaktypeKode = "O",
                    fra = LocalDate.of(2024, 1, 1),
                    til = LocalDate.of(2024, 12, 31),
                    maxdatoOrdinaer = LocalDate.of(2025, 1, 1),
                    maxdatoUnntak = null,
                    maxdatoAap = LocalDate.of(2021, 3, 1),
                ),
            )
        }
        val identifikator = testPerson.aktivIdent()
        val journalpostId =
            TestJournalposter.leggTil {
                person = testPerson
                digitalSøknad()
            }.journalpostId()

        val unleashGateway = gatewayProvider.provide(UnleashGateway::class) as FakeUnleashGateway
        unleashGateway.reset()

        startMottakAvJournalpost(journalpostId)

        util.ventPåSvar()

        dataSource.transaction { connection ->
            val behandling = BehandlingRepositoryImpl(connection)
                .hentAlleBehandlingerForJournalpost(journalpostId)
                .single { it.typeBehandling == TypeBehandling.Fordeling }
            assertThat(behandling.aktivtSteg()).isNotEqualTo(StegType.AVKLAR_FORDELING)
            assertThat(AvklaringsbehovRepositoryImpl(connection).hentAvklaringsbehovene(behandling.id).alle())
                .isEmpty()
        }

        assertThat(FssOppgaver.oppgaver[identifikator]).isNotEmpty()
    }

    /**
     * Starter flyten slik Kafka-handleren gjør: VurderRelevantDokumentForAAPJobbUtfører lagrer
     * innkommende journalpost og oppretter fordelingsbehandlingen.
     */
    private fun startMottakAvJournalpost(journalpostId: JournalpostId) {
        dataSource.transaction { connection ->
            FlytJobbRepository(connection).leggTil(
                JobbInput(VurderRelevantDokumentForAAPJobbUtfører)
                    .forSak(journalpostId.referanse)
                    .medJournalpostId(journalpostId)
            )
        }
    }

}

class FakeUnleashGateway : UnleashGateway {
    companion object : Factory<FakeUnleashGateway> {
        private val instance = FakeUnleashGateway()
        override fun konstruer() = instance
    }

    var enabledFeatures: MutableSet<FeatureToggle> = mutableSetOf()

    fun reset() {
        enabledFeatures = mutableSetOf()
    }

    override fun isEnabled(featureToggle: FeatureToggle): Boolean = featureToggle in enabledFeatures

    override fun isEnabled(featureToggle: FeatureToggle, userId: String): Boolean = featureToggle in enabledFeatures
}
