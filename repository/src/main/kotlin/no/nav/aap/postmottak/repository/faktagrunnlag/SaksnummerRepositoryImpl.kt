package no.nav.aap.postmottak.repository.faktagrunnlag

import no.nav.aap.komponenter.dbconnect.DBConnection
import no.nav.aap.komponenter.json.DefaultJsonMapper
import no.nav.aap.komponenter.json.DefaultJsonMapper.fromJson
import no.nav.aap.lookup.repository.Factory
import no.nav.aap.postmottak.avklaringsbehov.løsning.ForenkletDokument
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.JournalpostPåSak
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksinfo
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.SaksnummerRepository
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.Saksvurdering
import no.nav.aap.postmottak.faktagrunnlag.saksbehandler.dokument.sak.sistePerSaksnummer
import no.nav.aap.postmottak.gateway.AvsenderMottakerDto
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingId
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId

class SaksnummerRepositoryImpl(private val connection: DBConnection) : SaksnummerRepository {

    companion object : Factory<SaksnummerRepositoryImpl> {
        override fun konstruer(connection: DBConnection): SaksnummerRepositoryImpl {
            return SaksnummerRepositoryImpl(connection)
        }
    }

    override fun hentKelvinSaker(behandlingId: BehandlingId): List<Saksinfo> =
        connection.queryList<Saksinfo>(
            """
            SELECT s.* FROM (
                SELECT ID FROM INNHENTEDE_SAKER_FOR_BEHANDLING WHERE BEHANDLING_ID = ?
                ORDER BY OPPRETTET DESC, ID DESC LIMIT 1
            ) sakinfo
            JOIN SAKER_PAA_BEHANDLING s ON s.INNHENTEDE_SAKER_FOR_BEHANDLING_ID = sakinfo.ID
            ORDER BY s.ID
            """.trimIndent()
        ) {
            setParams { setLong(1, behandlingId.id) }
            setRowMapper { row ->
                Saksinfo(
                    row.getString("saksnummer"),
                    row.getPeriode("periode"),
                    row.getBoolean("avslag"),
                    row.getEnumOrNull("resultatkode"),
                    row.getBooleanOrNull("finnes_aapen_behandling"),
                    row.getBooleanOrNull("har_rett_naa_eller_i_framtiden"),
                )
            }
        }.sistePerSaksnummer()


    override fun lagreKelvinSak(
        behandlingId: BehandlingId,
        saksinfo: List<Saksinfo>
    ) {
        val id = connection.executeReturnKey(
            """
            INSERT INTO INNHENTEDE_SAKER_FOR_BEHANDLING (BEHANDLING_ID) VALUES (?)
        """.trimIndent()
        ) { setParams { setLong(1, behandlingId.id) } }

        connection.executeBatch(
            """
            INSERT INTO SAKER_PAA_BEHANDLING (
                INNHENTEDE_SAKER_FOR_BEHANDLING_ID,
                SAKSNUMMER,
                PERIODE,
                AVSLAG,
                RESULTATKODE,
                FINNES_AAPEN_BEHANDLING,
                HAR_RETT_NAA_ELLER_I_FRAMTIDEN)
                VALUES (?, ?, ?::daterange, ?, ?, ?, ?)
        """.trimIndent(), saksinfo
        ) {
            setParams {
                setLong(1, id)
                setString(2, it.saksnummer)
                setPeriode(3, it.periode)
                setBoolean(4, it.avslag)
                setEnumName(5, it.resultat)
                setBoolean(6, it.finnesÅpenBehandling)
                setBoolean(7, it.harRettNåEllerIFramtiden)
            }
        }
    }

    override fun lagreSakVurdering(behandlingId: BehandlingId, saksvurdering: Saksvurdering) {
        val avklaringId = connection.executeReturnKey(
            """
            INSERT INTO SAKSNUMMER_AVKLARING (SAKSNUMMER, GENERELL_SAK, OPPRETTET_NY, JOURNALPOSTTITTEL, AVSENDERMOTTAKER, DOKUMENTER, UNDER18)
            VALUES (?, ?, ?, ?, ?, ?, ?)
        """.trimIndent()
        ) {
            setParams {
                setString(1, saksvurdering.saksnummer)
                setBoolean(2, saksvurdering.generellSak)
                setBoolean(3, saksvurdering.opprettetNy)
                setString(4, saksvurdering.journalposttittel)
                setString(5, saksvurdering.avsenderMottaker?.let(DefaultJsonMapper::toJson))
                setString(6, saksvurdering.dokumenter?.let(DefaultJsonMapper::toJson))
                setBoolean(7, saksvurdering.under18)
            }
        }
        setVurderingInaktiv(behandlingId)

        connection.execute("""INSERT INTO SAKSVURDERING_GRUNNLAG (BEHANDLING_ID, SAKSNUMMER_AVKLARING_ID) VALUES (?, ?)""")
        { setParams { setLong(1, behandlingId.id); setLong(2, avklaringId) } }
    }

    override fun hentSakVurdering(behandlingId: BehandlingId): Saksvurdering? {
        return connection.queryFirstOrNull(
            """SELECT * FROM SAKSVURDERING_GRUNNLAG
            JOIN saksnummer_avklaring ON saksnummer_avklaring.id = SAKSVURDERING_GRUNNLAG.saksnummer_avklaring_id
            WHERE BEHANDLING_ID = ? AND AKTIV
        """
        ) {
            setParams { setLong(1, behandlingId.toLong()) }
            setRowMapper { row ->
                Saksvurdering(
                    row.getStringOrNull("SAKSNUMMER"),
                    row.getBoolean("GENERELL_SAK"),
                    row.getBoolean("OPPRETTET_NY"),
                    row.getStringOrNull("JOURNALPOSTTITTEL"),
                    row.getStringOrNull("AVSENDERMOTTAKER")?.let { fromJson<AvsenderMottakerDto>(it) },
                    row.getStringOrNull("DOKUMENTER")?.let { fromJson<List<ForenkletDokument>>(it) },
                    under18 = row.getBoolean("UNDER18"),
                )
            }
        }
    }

    private fun setVurderingInaktiv(behandlingId: BehandlingId) {
        connection.execute("""UPDATE SAKSVURDERING_GRUNNLAG SET AKTIV = FALSE WHERE BEHANDLING_ID = ? AND  AKTIV""") {
            setParams {
                setLong(
                    1,
                    behandlingId.id
                )
            }
        }
    }

    override fun kopier(fraBehandling: BehandlingId, tilBehandling: BehandlingId) {
        connection.execute(
            """
            INSERT INTO SAKSVURDERING_GRUNNLAG (SAKSNUMMER_AVKLARING_ID, BEHANDLING_ID)
            SELECT SAKSNUMMER_AVKLARING_ID, ? FROM SAKSVURDERING_GRUNNLAG WHERE BEHANDLING_ID = ? AND AKTIV
        """.trimIndent()
        ) {
            setParams {
                setLong(1, tilBehandling.id)
                setLong(2, fraBehandling.id)
            }
        }

        kopierKelvinSaker(fraBehandling, tilBehandling)
    }

    // Kopierer siste innhentede kelvinSaker-snapshot, siden hentKelvinSaker() kun leser den nyeste
    private fun kopierKelvinSaker(fraBehandling: BehandlingId, tilBehandling: BehandlingId) {
        val sisteInnhentedeSakerId = connection.queryFirstOrNull<Long>(
            """
            SELECT ID FROM INNHENTEDE_SAKER_FOR_BEHANDLING WHERE BEHANDLING_ID = ?
            ORDER BY OPPRETTET DESC, ID DESC LIMIT 1
        """.trimIndent()
        ) {
            setParams { setLong(1, fraBehandling.id) }
            setRowMapper { row -> row.getLong("ID") }
        } ?: return

        val nyInnhentedeSakerId = connection.executeReturnKey(
            """
            INSERT INTO INNHENTEDE_SAKER_FOR_BEHANDLING (BEHANDLING_ID) VALUES (?)
        """.trimIndent()
        ) { setParams { setLong(1, tilBehandling.id) } }

        connection.execute(
            """
            INSERT INTO SAKER_PAA_BEHANDLING (
                INNHENTEDE_SAKER_FOR_BEHANDLING_ID,
                SAKSNUMMER,
                PERIODE,
                AVSLAG,
                RESULTATKODE,
                FINNES_AAPEN_BEHANDLING,
                HAR_RETT_NAA_ELLER_I_FRAMTIDEN)
            SELECT ?, SAKSNUMMER, PERIODE, AVSLAG, RESULTATKODE, FINNES_AAPEN_BEHANDLING, HAR_RETT_NAA_ELLER_I_FRAMTIDEN
            FROM SAKER_PAA_BEHANDLING WHERE INNHENTEDE_SAKER_FOR_BEHANDLING_ID = ?
            ORDER BY ID
        """.trimIndent()
        ) {
            setParams {
                setLong(1, nyInnhentedeSakerId)
                setLong(2, sisteInnhentedeSakerId)
            }
        }
    }

    override fun hentSaksnummerForJournalpost(journalpostId: JournalpostId): String? =
        connection.queryFirstOrNull(
            """
            SELECT sa.SAKSNUMMER
            FROM SAKSVURDERING_GRUNNLAG sg
            JOIN SAKSNUMMER_AVKLARING sa ON sa.ID = sg.SAKSNUMMER_AVKLARING_ID
            JOIN BEHANDLING b ON b.ID = sg.BEHANDLING_ID
            WHERE b.JOURNALPOST_ID = ? AND sg.AKTIV
            ORDER BY sg.OPPRETTET_TID DESC
            LIMIT 1
            """.trimIndent()
        ) {
            setParams { setLong(1, journalpostId.referanse) }
            setRowMapper { row -> row.getStringOrNull("SAKSNUMMER") }
        }

    override fun hentJournalposterForSak(saksnummer: String): List<JournalpostPåSak> =
        connection.queryList(
            """
            WITH kandidater AS (
                SELECT JOURNALPOST_ID
                FROM JOURNALPOST
                WHERE SAKSNUMMER = ?
                UNION
                SELECT b.JOURNALPOST_ID
                FROM SAKSVURDERING_GRUNNLAG sg
                JOIN SAKSNUMMER_AVKLARING sa ON sa.ID = sg.SAKSNUMMER_AVKLARING_ID
                JOIN BEHANDLING b ON b.ID = sg.BEHANDLING_ID
                WHERE sa.SAKSNUMMER = ? AND sg.AKTIV
            )
            SELECT k.JOURNALPOST_ID, j.STATUS, j.MOTTATT_DATO, j.KANAL, j.TEMA
            FROM kandidater k
            LEFT JOIN LATERAL (
                SELECT SAKSNUMMER, STATUS, MOTTATT_DATO, KANAL, TEMA
                FROM JOURNALPOST
                WHERE JOURNALPOST_ID = k.JOURNALPOST_ID
                ORDER BY OPPRETTET_TID DESC, ID DESC
                LIMIT 1
            ) j ON TRUE
            LEFT JOIN LATERAL (
                SELECT sa.SAKSNUMMER
                FROM SAKSVURDERING_GRUNNLAG sg
                JOIN SAKSNUMMER_AVKLARING sa ON sa.ID = sg.SAKSNUMMER_AVKLARING_ID
                JOIN BEHANDLING b ON b.ID = sg.BEHANDLING_ID
                WHERE b.JOURNALPOST_ID = k.JOURNALPOST_ID AND sg.AKTIV
                ORDER BY sg.OPPRETTET_TID DESC, sg.ID DESC
                LIMIT 1
            ) s ON TRUE
            WHERE COALESCE(j.SAKSNUMMER, s.SAKSNUMMER) = ?
            ORDER BY k.JOURNALPOST_ID
            """.trimIndent()
        ) {
            setParams {
                setString(1, saksnummer)
                setString(2, saksnummer)
                setString(3, saksnummer)
            }
            setRowMapper { row ->
                JournalpostPåSak(
                    journalpostId = JournalpostId(row.getLong("JOURNALPOST_ID")),
                    journalstatus = row.getEnumOrNull("STATUS"),
                    mottattDato = row.getLocalDateOrNull("MOTTATT_DATO"),
                    kanal = row.getEnumOrNull("KANAL"),
                    tema = row.getStringOrNull("TEMA"),
                )
            }
        }

    override fun eksistererAvslagPåTidligereBehandling(behandlingId: BehandlingId): Boolean {
        val kelvinSaker = hentKelvinSaker(behandlingId)
        return kelvinSaker.any { it.avslag }
    }
}
