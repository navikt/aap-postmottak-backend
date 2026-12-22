package no.nav.aap.postmottak.repository.avklaringsbehov

import no.nav.aap.komponenter.dbconnect.DBConnection
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.dbtest.TestDataSource
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.kontrakt.avklaringsbehov.Definisjon
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.kontrakt.steg.StegType
import no.nav.aap.postmottak.repository.behandling.BehandlingRepositoryImpl
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Tag
import org.junit.jupiter.api.Test
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit

@Tag("db")
class AvklaringsbehovRepositoryImplTest {

    private lateinit var dataSource: TestDataSource

    @BeforeEach
    fun setup() {
        dataSource = TestDataSource()
    }

    @AfterEach
    fun tearDown() = dataSource.close()

    @Test
    fun `opprett gjenbruker avklaringsbehovet når samme definisjon opprettes på nytt`() {
        val behandlingId = opprettBehandling()

        dataSource.transaction { connection ->
            val avklaringsbehovRepository = AvklaringsbehovRepositoryImpl(connection)
            avklaringsbehovRepository.opprett(behandlingId, Definisjon.AVKLAR_TEMA, StegType.AVKLAR_TEMA)
            avklaringsbehovRepository.opprett(behandlingId, Definisjon.AVKLAR_TEMA, StegType.AVKLAR_TEMA)
        }

        val avklaringsbehov = dataSource.transaction { AvklaringsbehovRepositoryImpl(it).hent(behandlingId) }
        assertThat(avklaringsbehov).singleElement().satisfies({
            assertThat(it.definisjon).isEqualTo(Definisjon.AVKLAR_TEMA)
            assertThat(it.historikk).hasSize(2)
        })
    }

    @Test
    fun `samtidig opprettelse av samme avklaringsbehov gir ett behov og feiler ikke`() {
        val behandlingId = opprettBehandling()

        val samtidigOpprettelse = dataSource.transaction { connection ->
            AvklaringsbehovRepositoryImpl(connection)
                .opprett(behandlingId, Definisjon.AVKLAR_TEMA, StegType.AVKLAR_TEMA)

            val annenTransaksjon = CompletableFuture.runAsync {
                dataSource.transaction {
                    AvklaringsbehovRepositoryImpl(it)
                        .opprett(behandlingId, Definisjon.AVKLAR_TEMA, StegType.AVKLAR_TEMA)
                }
            }
            ventTilEnTransaksjonVenterPåLås(connection, annenTransaksjon)
            annenTransaksjon
        }

        samtidigOpprettelse.get(10, TimeUnit.SECONDS)

        val avklaringsbehov = dataSource.transaction { AvklaringsbehovRepositoryImpl(it).hent(behandlingId) }
        assertThat(avklaringsbehov).singleElement().satisfies({
            assertThat(it.historikk).hasSize(2)
        })
    }

    private fun opprettBehandling(): BehandlingId = dataSource.transaction {
        BehandlingRepositoryImpl(it).opprettBehandling(JournalpostId(11111), TypeBehandling.Journalføring)
    }

    private fun ventTilEnTransaksjonVenterPåLås(connection: DBConnection, annenTransaksjon: CompletableFuture<Void>) {
        val frist = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < frist) {
            check(!annenTransaksjon.isDone) { "Den andre transaksjonen ble ferdig uten å vente på låsen" }
            // pg_stat_activity leses fra et øyeblikksbilde som ellers varer hele transaksjonen
            connection.queryFirst("SELECT 1 AS tomt FROM pg_stat_clear_snapshot()") { setRowMapper { } }
            val antallSomVenter = connection.queryFirst(
                """
                SELECT count(*) AS antall FROM pg_stat_activity
                WHERE wait_event_type = 'Lock' AND datname = current_database()
                """.trimIndent()
            ) {
                setRowMapper { it.getInt("antall") }
            }
            if (antallSomVenter > 0) return
            Thread.sleep(20)
        }
        error("Den andre transaksjonen ventet aldri på låsen")
    }
}
