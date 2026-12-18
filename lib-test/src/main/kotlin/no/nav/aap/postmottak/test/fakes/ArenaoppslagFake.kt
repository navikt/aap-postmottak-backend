package no.nav.aap.postmottak.test.fakes

import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import io.ktor.http.*
import io.ktor.serialization.jackson.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import no.nav.aap.arenaoppslag.kontrakt.apiv1.ArenaVedtak
import no.nav.aap.arenaoppslag.kontrakt.apiv1.HarHistorikkRequest
import no.nav.aap.arenaoppslag.kontrakt.apiv1.HistorikkStatusDetaljResponse
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SakOgVedtakInfoRequest
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SakOgVedtakInfoResponse
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SignifikantHistorikkRequest
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SisteSakDetaljer
import no.nav.aap.arenaoppslag.kontrakt.apiv1.SisteUtbetalingerRequest
import no.nav.aap.arenaoppslag.kontrakt.apiv1.VedtakMedMaksdato
import no.nav.aap.postmottak.test.modell.TestArenaSak
import no.nav.aap.postmottak.test.modell.TestPersoner

fun Application.arenaoppslagFake() {
    install(ContentNegotiation) {
        jackson {
            registerModule(JavaTimeModule())
            disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        }
    }

    routing {
        post("/api/v1/person/historikk") {
            val parsedRequest = call.receive<HarHistorikkRequest>()

            val testPerson = TestPersoner.hentPerson(parsedRequest.personidentifikator)

            if (testPerson?.harHistorikkIArena == true) {
                call.respond("""{"harHistorikk": true}""")
                return@post
            }
            call.respond("""{"harHistorikk": false}""")
        }

        post("/api/v1/person/historikk/signifikant") {
            val parsedRequest = call.receive<SignifikantHistorikkRequest>()
            val testPerson = TestPersoner.hentPerson(parsedRequest.personidentifikator)
            if (testPerson?.harHistorikkIArena == true) {
                call.respond(
                    """
                    {
                      "harSignifikantHistorikk" : true,
                      "ukjentResponsfelt": {"verdi": true},
                      "signifikanteVedtak" : [
                        {
                          "sakId": 1234,
                          "statusKode": "AKTIV",
                          "vedtaktypeKode": null,
                          "fraOgMed": null,
                          "tilDato": null,
                          "rettighetkode": "AAP",
                          "utfallkode": null,
                          "vedtakId": 5678,
                          "aktivitetsfaseKode": "UA",
                          "ukjentVedtaksfelt": {"verdier": [1, 2]}
                        }
                      ]
                    }
                    """.trimIndent()
                )
            } else {
                call.respond(
                    """
                    {
                      "harSignifikantHistorikk" : false,
                      "signifikanteVedtak" : [ ]
                    }
                    """.trimIndent()
                )
            }
        }

        post("/api/v1/person/historikk/status/detalj") {
            val parsedRequest = call.receive<SignifikantHistorikkRequest>()
            val arenaSak = TestPersoner.hentPerson(parsedRequest.personidentifikator)?.arenaSak

            if (arenaSak == null) {
                call.respond(HistorikkStatusDetaljResponse.ingen)
                return@post
            }

            call.respond(
                HistorikkStatusDetaljResponse(
                    telleverk = null,
                    sisteSakOgVedtak = arenaSak.tilSisteSakDetaljer(),
                    sisteUtbetalingDato = arenaSak.sisteUtbetalingsdato,
                )
            )
        }

        post("/api/v1/person/historikk/status/sak-og-vedtak-info") {
            val request = call.receive<SakOgVedtakInfoRequest>()
            val arenaSak = TestPersoner.hentPerson(request.personidentifikator)?.arenaSak

            call.respond(
                SakOgVedtakInfoResponse(
                    sisteSakOgVedtak = arenaSak?.tilSisteSakDetaljer(),
                    harVedtakUnderBehandling = false,
                )
            )
        }

        post("/api/v1/utbetalinger/siste") {
            val parsedRequest = call.receive<SisteUtbetalingerRequest>()
            val arenaSak = TestPersoner.hentPerson(parsedRequest.personidentifikator)?.arenaSak

            if (arenaSak == null) {
                call.respond(HttpStatusCode.NotFound)
                return@post
            }

            call.respond("""{"utbetalingsdato": "${arenaSak.sisteUtbetalingsdato}"}""")
        }

    }
}

private fun TestArenaSak.tilSisteSakDetaljer(): SisteSakDetaljer = SisteSakDetaljer(
    sakId = sakId,
    saknummer = saknummer,
    sakStatus = sakStatus,
    sakRegistrert = sakRegistrert,
    sakAvsluttet = sakAvsluttet,
    unntaksvilkaarInnvilget = null,
    unntaksvilkaarGjelderFra = null,
    sisteVedtak = VedtakMedMaksdato(
        vedtakId = sisteVedtak.vedtakId,
        aktfaseKode = sisteVedtak.aktfaseKode,
        vedtaktypeKode = sisteVedtak.vedtaktypeKode,
        vedtakstatuskode = sisteVedtak.vedtakstatuskode,
        fra = sisteVedtak.fra,
        til = sisteVedtak.til,
        maxdatoOrdinaer = sisteVedtak.maxdatoOrdinaer,
        maxdatoUnntak = sisteVedtak.maxdatoUnntak,
        maxdatoAap = sisteVedtak.maxdatoAap,
    ),
    vedtakene = listOf(
        ArenaVedtak(
            sakId = sakId,
            vedtaktypeKode = sisteVedtak.vedtaktypeKode,
            statusKode = sisteVedtak.vedtakstatuskode,
            fraOgMed = sisteVedtak.fra,
            tilDato = sisteVedtak.til,
            rettighetkode = "AAP",
            utfallkode = "JA",
            vedtakId = sisteVedtak.vedtakId,
            aktivitetsfaseKode = sisteVedtak.aktfaseKode,
        )
    ),
)
