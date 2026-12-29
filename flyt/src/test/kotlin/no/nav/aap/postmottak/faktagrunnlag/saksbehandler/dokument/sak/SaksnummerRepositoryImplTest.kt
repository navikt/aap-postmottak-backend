package no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak

import no.nav.aap.komponenter.dbconnect.DBConnection
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.dbtest.TestDataSource
import no.nav.aap.komponenter.type.Periode
import no.nav.aap.postmottak.gateway.BehandlingsflytSaksInfoTilPostmottak
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingRepository
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.repository.behandling.BehandlingRepositoryImpl
import no.nav.aap.postmottak.repository.faktagrunnlag.SaksnummerRepositoryImpl
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Tag
import java.time.LocalDate

@Tag("db")
class SaksnummerRepositoryImplTest {

    private lateinit var dataSource: TestDataSource

    @BeforeEach
    fun setup() {
        dataSource = TestDataSource()
    }

    @AfterEach
    fun tearDown() = dataSource.close()

    fun getPeriode() = Periode(LocalDate.of(2021, 1, 1), LocalDate.of(2022, 1, 31))
    val saksinfo: List<Saksinfo> = listOf(
        BehandlingsflytSaksInfoTilPostmottak(
            "sak: 1",
            getPeriode(),
            null,
            finnesÅpenBehandling = true,
            null
        ).tilSaksinfo(),
        BehandlingsflytSaksInfoTilPostmottak(
            "sak: 2",
            getPeriode(),
            null,
            finnesÅpenBehandling = true,
            null
        ).tilSaksinfo()
    )

    @Test
    fun hentSaksnummre() {
        inContext {
            val behandlingId = behandlingRepository.opprettBehandling(JournalpostId(1), TypeBehandling.Journalføring)
            saksnummerRepository.lagreKelvinSak(behandlingId, saksinfo)

            val actual = saksnummerRepository.hentKelvinSaker(behandlingId)

            assertThat(actual).isEqualTo(saksinfo)
        }
    }

    @Test
    fun `henter siste lagrede rad per saksnummer fra siste oppslag`() {
        inContext {
            val behandlingId = behandlingRepository.opprettBehandling(JournalpostId(1), TypeBehandling.Journalføring)
            val sak = saksinfo.first()
            val oppdatertSak = sak.copy(finnesÅpenBehandling = false)
            val nySak = sak.copy(saksnummer = "sak: 3")
            saksnummerRepository.lagreKelvinSak(behandlingId, saksinfo)
            saksnummerRepository.lagreKelvinSak(
                behandlingId,
                listOf(sak, nySak, oppdatertSak),
            )

            assertThat(saksnummerRepository.hentKelvinSaker(behandlingId))
                .containsExactlyInAnyOrder(oppdatertSak, nySak)
        }
    }

    @Test
    fun lagreKelvinSak() {
        inContext {
            val behandlingId = behandlingRepository.opprettBehandling(JournalpostId(1), TypeBehandling.Journalføring)

            saksnummerRepository.lagreKelvinSak(behandlingId, saksinfo)

            val actual = connection.queryFirst(
                """
                SELECT COUNT(*) as count FROM SAKER_PAA_BEHANDLING""".trimIndent()
            ) {
                setRowMapper { it.getInt("count") }
            }

            assertThat(actual).isEqualTo(2)
        }

    }

    @Test
    fun `lagrer saksnummeravklaring på behandling`() {
        val saksnummer = "234234"
        val behandlingId =
            inContext { behandlingRepository.opprettBehandling(JournalpostId(1), TypeBehandling.Journalføring) }
        inContext { saksnummerRepository.lagreSakVurdering(behandlingId, Saksvurdering(saksnummer)) }
        inContext {
            val actual = saksnummerRepository.hentSakVurdering(behandlingId)
            assertThat(actual?.saksnummer).isEqualTo(saksnummer)
        }

    }

    @Test
    fun `kan ikke ha to aktive vurderinger på samme behandling`() {
        val saksnummer = "234234"
        val behandlingId =
            inContext { behandlingRepository.opprettBehandling(JournalpostId(1), TypeBehandling.Journalføring) }
        inContext { saksnummerRepository.lagreSakVurdering(behandlingId, Saksvurdering(saksnummer)) }

        catchThrowable {
            dataSource.transaction {
                it.execute(
                    """insert INTO SAKSVURDERING_GRUNNLAG (behandling_Id, SAKSNUMMER_AVKLARING_ID) 
             SELECT ?, id FROM SAKSNUMMER_AVKLARING LIMIT 1""".trimMargin()
                ) { setParams { setLong(1, behandlingId.toLong()) } }
            }
        }
    }

    @Test
    fun `hvis to vurderinger blir lagt på samme sak blir den første deaktivert`() {
        val behandlingId =
            inContext { behandlingRepository.opprettBehandling(JournalpostId(1), TypeBehandling.Journalføring) }
        inContext { saksnummerRepository.lagreSakVurdering(behandlingId, Saksvurdering("YOLO")) }
        inContext { saksnummerRepository.lagreSakVurdering(behandlingId, Saksvurdering("SWAG")) }

        assertThat(inContext { saksnummerRepository.hentSakVurdering(behandlingId)?.saksnummer }).isEqualTo("SWAG")
    }

    @Test
    fun `kan kopiere vurdering fra en behnadling til en annen`() {
        val journalpostId = JournalpostId(1)
        inContext {
            val fraBehandling = behandlingRepository.opprettBehandling(journalpostId, TypeBehandling.Journalføring)
            val tilBehandling = behandlingRepository.opprettBehandling(journalpostId, TypeBehandling.DokumentHåndtering)
            saksnummerRepository.lagreSakVurdering(fraBehandling, Saksvurdering(generellSak = true))
            saksnummerRepository.kopier(fraBehandling, tilBehandling)

            assertThat(saksnummerRepository.hentSakVurdering(tilBehandling)?.generellSak).isTrue()
        }
    }

    @Test
    fun `kan kopiere kelvinSaker fra en behandling til en annen`() {
        val journalpostId = JournalpostId(1)
        inContext {
            val fraBehandling = behandlingRepository.opprettBehandling(journalpostId, TypeBehandling.Journalføring)
            val tilBehandling = behandlingRepository.opprettBehandling(journalpostId, TypeBehandling.DokumentHåndtering)
            val oppdatertSak = saksinfo.first().copy(finnesÅpenBehandling = false)
            saksnummerRepository.lagreKelvinSak(fraBehandling, saksinfo + oppdatertSak)
            saksnummerRepository.kopier(fraBehandling, tilBehandling)

            assertThat(saksnummerRepository.hentKelvinSaker(tilBehandling))
                .containsExactlyInAnyOrder(oppdatertSak, saksinfo.last())
        }
    }

    private class TestContext(val connection: DBConnection) {
        val saksnummerRepository: SaksnummerRepository = SaksnummerRepositoryImpl(connection)
        val behandlingRepository: BehandlingRepository = BehandlingRepositoryImpl(connection)
    }

    private fun <T> inContext(block: TestContext.() -> T): T {
        return dataSource.transaction {
            TestContext(it).let(block)
        }
    }

}