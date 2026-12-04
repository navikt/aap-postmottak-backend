package no.nav.aap.postmottak.repository.fordeler

import no.nav.aap.fordeler.InnkommendeJournalpost
import no.nav.aap.fordeler.InnkommendeJournalpostStatus
import no.nav.aap.fordeler.Regelresultat
import no.nav.aap.fordeler.ÅrsakTilStatus
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.dbtest.TestDataSource
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.test.modell.TestPerson
import no.nav.aap.postmottak.test.modell.genererIdent
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.Tag
import java.time.LocalDate
import java.time.LocalDateTime
import kotlin.random.Random

@Tag("db")
class InnkommendeJournalpostRepositoryImplTest {
    private lateinit var dataSource: TestDataSource

    @BeforeEach
    fun beforeEach() {
        dataSource = TestDataSource()
    }

    @AfterEach
    fun tearDown() = dataSource.close()


    @Test
    fun `Kan lagre og hente innkommende journalpost uten regelresulat`() {
        val innkommendeJournalpost = InnkommendeJournalpost(
            journalpostId = JournalpostId(1),
            status = InnkommendeJournalpostStatus.IGNORERT,
            årsakTilStatus = ÅrsakTilStatus.ALLEREDE_JOURNALFØRT,
            behandlingstema = "behandlingstema",
            brevkode = "brevkode",
            brukerId = null,
        )

        dataSource.transaction { connection ->
            val innkommendeJournalpostRepository = InnkommendeJournalpostRepositoryImpl(connection)
            innkommendeJournalpostRepository.lagre(innkommendeJournalpost)
        }
        val hentetInnkommendeJournalpost = dataSource.transaction { connection ->
            val innkommendeJournalpostRepository = InnkommendeJournalpostRepositoryImpl(connection)
            innkommendeJournalpostRepository.hent(innkommendeJournalpost.journalpostId)
        }

        assertThat(hentetInnkommendeJournalpost).isEqualTo(innkommendeJournalpost)

    }


    @Test
    fun `Kan lagre og hente innkommende journalpost med regelresulat`() {
        val journalpostId = JournalpostId(100)
        val innkommendeJournalpost = InnkommendeJournalpost(
            journalpostId = journalpostId,
            status = InnkommendeJournalpostStatus.EVALUERT,
            behandlingstema = "behandlingstema",
            brevkode = "brevkode",
            regelresultat = Regelresultat(
                mapOf(
                    "KelvinSakRegel" to false,
                    "ArenaSakRegel" to false,
                    "ErIkkeReisestønadRegel" to true,
                    "ErIkkeAnkeRegel" to true,
                    "yolo" to true
                ),
                forJournalpost = journalpostId.referanse,
                systemNavn = "KELVIN"
            ),
            brukerId = Random.nextInt().toString(),
        )

        val id = dataSource.transaction { connection ->
            val innkommendeJournalpostRepository = InnkommendeJournalpostRepositoryImpl(connection)
            innkommendeJournalpostRepository.lagre(innkommendeJournalpost)
        }


        val hentetRegel = dataSource.transaction { connection ->
            RegelRepositoryImpl(connection).hentRegelresultat(journalpostId)
        }
        assertThat(hentetRegel).isEqualTo(innkommendeJournalpost.regelresultat)

        val hentetRegelPåId = dataSource.transaction { connection ->
            RegelRepositoryImpl(connection).hentRegelresultat(id, journalpostId)
        }
        assertThat(hentetRegelPåId).isEqualTo(innkommendeJournalpost.regelresultat)

        val hentetInnkommendeJournalpost =
            dataSource.transaction {
                val innkommendeJournalpostRepository = InnkommendeJournalpostRepositoryImpl(it)
                innkommendeJournalpostRepository.hent(innkommendeJournalpost.journalpostId)
            }

        assertThat(hentetInnkommendeJournalpost).isEqualTo(innkommendeJournalpost)
    }

    @Test
    fun `update oppdaterer eksisterende rad og legger til regelresultat uten å opprette ny rad`() {
        val journalpostId = JournalpostId(200)
        val brukerId = Random.nextInt().toString()
        val uten = InnkommendeJournalpost(
            journalpostId = journalpostId,
            status = InnkommendeJournalpostStatus.EVALUERT,
            behandlingstema = "behandlingstema",
            brevkode = "brevkode",
            enhet = "4491",
            brukerId = brukerId,
        )
        val regelresultat = Regelresultat(
            mapOf("KelvinSakRegel" to true, "ArenaSakRegel" to false, "ErIkkeReisestønadRegel" to true, "ErIkkeAnkeRegel" to true),
            forJournalpost = journalpostId.referanse,
            systemNavn = "KELVIN"
        )

        val id = dataSource.transaction { InnkommendeJournalpostRepositoryImpl(it).lagre(uten) }
        dataSource.transaction {
            InnkommendeJournalpostRepositoryImpl(it).update(uten.copy(regelresultat = regelresultat))
        }

        dataSource.transaction { connection ->
            val repo = InnkommendeJournalpostRepositoryImpl(connection)
            assertThat(repo.hentId(journalpostId)).isEqualTo(id)
            assertThat(repo.hent(journalpostId)).isEqualTo(uten.copy(regelresultat = regelresultat))
            assertThat(repo.finn(Ident(brukerId))).hasSize(1)
        }
    }

    @Test
    fun `update erstatter tidligere regelresultat`() {
        val journalpostId = JournalpostId(201)
        fun resultat(kelvin: Boolean) = Regelresultat(
            mapOf("KelvinSakRegel" to kelvin, "ArenaSakRegel" to !kelvin, "ErIkkeReisestønadRegel" to true, "ErIkkeAnkeRegel" to kelvin),
            forJournalpost = journalpostId.referanse,
            systemNavn = if (kelvin) "KELVIN" else "ARENA"
        )
        val opprinnelig = InnkommendeJournalpost(
            journalpostId = journalpostId,
            status = InnkommendeJournalpostStatus.EVALUERT,
            behandlingstema = null,
            brevkode = null,
            regelresultat = resultat(true),
        )
        dataSource.transaction { InnkommendeJournalpostRepositoryImpl(it).lagre(opprinnelig) }
        dataSource.transaction {
            InnkommendeJournalpostRepositoryImpl(it).update(opprinnelig.copy(regelresultat = resultat(false)))
        }

        val hentet = dataSource.transaction { InnkommendeJournalpostRepositoryImpl(it).hent(journalpostId) }
        assertThat(hentet.regelresultat).isEqualTo(resultat(false))
    }

    @Test
    fun `update feiler om raden ikke finnes`() {
        val ikkeLagret = InnkommendeJournalpost(
            journalpostId = JournalpostId(202),
            status = InnkommendeJournalpostStatus.EVALUERT,
            behandlingstema = null,
            brevkode = null,
        )
        assertThatThrownBy {
            dataSource.transaction { InnkommendeJournalpostRepositoryImpl(it).update(ikkeLagret) }
        }.isNotNull()
    }

    @Test
    fun `Kan lese rader med historiske statuser`() {
        listOf(
            InnkommendeJournalpostStatus.VIDERSENDT_TIL_KELVIN,
            InnkommendeJournalpostStatus.VIDERESENDT_TIL_ARENA,
            InnkommendeJournalpostStatus.GOSYS_JFR,
        ).forEachIndexed { i, status ->
            val jp = InnkommendeJournalpost(
                journalpostId = JournalpostId(300L + i),
                status = status,
                behandlingstema = null,
                brevkode = null,
            )
            dataSource.transaction { InnkommendeJournalpostRepositoryImpl(it).lagre(jp) }
            val hentet = dataSource.transaction { InnkommendeJournalpostRepositoryImpl(it).hent(jp.journalpostId) }
            assertThat(hentet.status).isEqualTo(status)
        }
    }

    @Test
    fun eksisterer() {
        val journalpostId = JournalpostId(1)
        
        val brukerId = Random.nextInt().toString()
        val innkommendeJournalpost = InnkommendeJournalpost(
            journalpostId = journalpostId,
            status = InnkommendeJournalpostStatus.EVALUERT,
            behandlingstema = "behandlingstema",
            brevkode = "brevkode",
            regelresultat = Regelresultat(
                mapOf(
                    "KelvinSakRegel" to false,
                    "ArenaSakRegel" to false,
                    "ErIkkeReisestønadRegel" to true,
                    "ErIkkeAnkeRegel" to true,
                    "yolo" to true
                ),
                forJournalpost = journalpostId.referanse,
                systemNavn = "KELVIN"
            ),
            brukerId = brukerId,
        )
        assertFalse(dataSource.transaction { connection ->
            val innkommendeJournalpostRepository = InnkommendeJournalpostRepositoryImpl(connection)
            innkommendeJournalpostRepository.eksisterer(journalpostId)
        })

        assertTrue(dataSource.transaction { connection ->
            val innkommendeJournalpostRepository = InnkommendeJournalpostRepositoryImpl(connection)
            innkommendeJournalpostRepository.lagre(innkommendeJournalpost)
            innkommendeJournalpostRepository.eksisterer(journalpostId)
        })
        
        assertThat(dataSource.transaction { connection ->
            val innkommendeJournalpostRepository = InnkommendeJournalpostRepositoryImpl(connection)
            innkommendeJournalpostRepository.finn(Ident(brukerId))
        }.single()).isEqualTo(innkommendeJournalpost)
    }

    @Test
    fun `bare andre journalposter registrert etter vent på søkerens identer teller`() {
        val historiskIdent = Ident(genererIdent(LocalDate.now().minusYears(19)).identifikator, aktivIdent = false)
        val person = TestPerson().let { it.copy(identer = it.identer + historiskIdent) }
        val annenPerson = TestPerson()
        fun innkommende(id: Long, brukerId: String) = InnkommendeJournalpost(
            journalpostId = JournalpostId(id),
            status = InnkommendeJournalpostStatus.EVALUERT,
            behandlingstema = null,
            brevkode = null,
            brukerId = brukerId,
        )

        dataSource.transaction { connection ->
            val repository = InnkommendeJournalpostRepositoryImpl(connection)
            repository.lagre(innkommende(301, person.aktivIdent().identifikator))
            repository.lagre(innkommende(302, historiskIdent.identifikator))
            repository.lagre(innkommende(303, annenPerson.aktivIdent().identifikator))
        }

        dataSource.transaction(readOnly = true) { connection ->
            val repository = InnkommendeJournalpostRepositoryImpl(connection)
            val før = LocalDateTime.now().minusDays(1)
            val hovedjournalpost = JournalpostId(301)
            assertThat(repository.harNyJournalpostEtter(person.identer.toList(), før, hovedjournalpost)).isTrue()
            assertThat(repository.harNyJournalpostEtter(listOf(person.aktivIdent()), før, hovedjournalpost)).isFalse()
            assertThat(repository.harNyJournalpostEtter(person.identer.toList(), før.plusDays(2), hovedjournalpost)).isFalse()
        }
    }
}
