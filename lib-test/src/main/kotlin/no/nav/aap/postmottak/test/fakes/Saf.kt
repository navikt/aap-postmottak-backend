package no.nav.aap.postmottak.test.fakes

import com.fasterxml.jackson.databind.SerializationFeature
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import io.ktor.http.ContentDisposition
import io.ktor.http.ContentType
import io.ktor.http.HttpHeaders
import io.ktor.http.HttpStatusCode
import io.ktor.serialization.jackson.jackson
import io.ktor.server.application.Application
import io.ktor.server.application.install
import io.ktor.server.application.log
import io.ktor.server.plugins.contentnegotiation.ContentNegotiation
import io.ktor.server.request.receive
import io.ktor.server.response.header
import io.ktor.server.response.respond
import io.ktor.server.response.respondOutputStream
import io.ktor.server.response.respondText
import io.ktor.server.routing.get
import io.ktor.server.routing.post
import io.ktor.server.routing.routing
import no.nav.aap.komponenter.json.DefaultJsonMapper
import no.nav.aap.postmottak.gateway.SafDokumentoversikt
import no.nav.aap.postmottak.gateway.SafOversiktDokument
import no.nav.aap.postmottak.gateway.SafJournalpostOversikt
import no.nav.aap.postmottak.gateway.SafSideInfo
import no.nav.aap.postmottak.gateway.SafVariantformat
import no.nav.aap.postmottak.gateway.SafVisningsvariant
import no.nav.aap.postmottak.journalpostogbehandling.behandling.dokumenter.KanalFraKodeverk
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Dokument
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.DokumentInfoId
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Filtype

fun Application.safFake(
    sakerRespons: String = ingenSakerRespons()
) {

    install(ContentNegotiation) {
        jackson {
            registerModule(JavaTimeModule())
            disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
        }
    }

    routing {
        get("/rest/hentdokument/{journalpostId}/{dokumentInfoId}/{variantFormat}") {
            call.response.header(
                HttpHeaders.ContentDisposition,
                ContentDisposition.Attachment.withParameter(ContentDisposition.Parameters.FileName, "ktor_logo.pdf")
                    .toString()
            )
            val journalpostId = call.parameters["journalpostId"]?.toLong()
            if (journalpostId == null) {
                call.respond(HttpStatusCode.BadRequest, "Mangler eller ugyldig journalpostId")
                return@get
            }
            val dokumentInfoId = call.parameters["dokumentInfoId"]

            val testJournalpost = TestJournalposter.hentJournalpost(journalpostId)
            // Om dokumentet som etterspørres er JSON avgjøres av variantene på dokumentet i
            // testJournalpost.dokumenter (satt sammen med digitalSøknad, se TestJournalPostBuilder).
            val erJsonDokument = testJournalpost?.dokumenter
                ?.find { it.dokumentInfoId.dokumentInfoId == dokumentInfoId }
                ?.varianter?.any { it.filtype == Filtype.JSON }
                ?: false

            if (erJsonDokument) {
                call.response.header(HttpHeaders.ContentType, ContentType.Application.Json.toString())
                call.respondText(
                    testJournalpost.digitalSøknad?.let { DefaultJsonMapper.toJson(it) } ?: "{}"
                )
                return@get
            }

            call.response.header(HttpHeaders.ContentType, ContentType.Application.Pdf.toString())
            call.respondOutputStream {
                val ressurs = this.javaClass.classLoader.getResourceAsStream("sample.pdf")
                    ?: error("Fant ikke sample.pdf på classpath")
                ressurs.copyTo(this)
            }
        }
        post("/graphql") {
            val body = call.receive<String>()

            if (body.contains("dokumentoversiktBruker")) {
                val request = DefaultJsonMapper.objectMapper().readTree(body)
                val variables = request.required("variables")
                val antall = variables.required("antall").intValue()
                val offset = variables["etter"]?.takeUnless { it.isNull }?.asText()?.toInt() ?: 0
                val journalposter = TestJournalposter.hentJournalposter(variables.required("fnr").asText())
                    .filter { it.tema == "AAP" }
                    .sortedWith(compareByDescending<TestJournalPost> { it.mottattTid }.thenByDescending { it.journalpostId })
                val side = journalposter.drop(offset).take(antall)
                val neste = offset + side.size
                call.respond(mapOf("data" to mapOf(
                    "dokumentoversiktBruker" to SafDokumentoversikt(
                        journalposter = side.map { journalpost ->
                            SafJournalpostOversikt(
                                journalpost.journalpostId.toString(), "Søknad om AAP", journalpost.mottattTid,
                                journalpost.tema, null, journalpost.tilJournalpost().dokumenter.map { dokument ->
                                    SafOversiktDokument(
                                        dokument.dokumentInfoId.dokumentInfoId, dokument.tittel, null,
                                        dokument.varianter.map {
                                            SafVisningsvariant(SafVariantformat.valueOf(it.variantformat.name), true, null)
                                        }
                                    )
                                }
                            )
                        },
                        sideInfo = SafSideInfo(neste.toString(), neste < journalposter.size)
                    )
                )))
            } else if (body.contains("tilknyttedeJournalposter")) {
                val request = DefaultJsonMapper.objectMapper().readTree(body)
                val dokumentInfoId = DokumentInfoId(request["variables"]["dokumentInfoId"].asText())
                check(request["query"].asText().contains("tilknytning: GJENBRUK"))
                call.respond(
                    mapOf("data" to mapOf(
                        "tilknyttedeJournalposter" to TestJournalposter.hentTilknyttedeJournalposter(dokumentInfoId)
                    ))
                )
            } else if (body.contains("saker")) {
                call.respondText(sakerRespons)
            } else {
                val journalpostId = body.substringAfter("\"journalpostId\" : \"").substringBefore("\"").trim()
                this@safFake.log.info("Henter dokumenter for journalpost {}", journalpostId)

                val testJournalpost = TestJournalposter.hentJournalpost(journalpostId.toLong()) ?: TestJournalPost(
                    journalpostId = journalpostId.toLong()
                )

                call.respondText(
                    """
                    { "data":
                    {"journalpost":
                        {
                          "journalpostId": "$journalpostId",
                          "personident": "3",
                          "bruker": {
                            "id": "${finnBrukerId(testJournalpost)}",
                            "type": "${finnBrukerType(testJournalpost)}"
                          },
                          ${getAvsenderMottaker(testJournalpost)}
                          "tittel": "Søknad om AAP",
                          "journalstatus": "${testJournalpost.status.name}",
                          "journalfoerendeEnhet": ${finnJournalførendeEnhet(testJournalpost)},
                          "mottattDato": "${testJournalpost.mottattTid.toLocalDate()}",
                          "tema": "${testJournalpost.tema}",
                          "kanal": "${testJournalpost.kanal.name}",
                          "relevanteDatoer": [
                            {
                            "dato": "${testJournalpost.mottattTid}",
                            "datotype": "DATO_REGISTRERT"
                            }
                          ], 
                          "sak": ${finnSak(testJournalpost)},
                          "dokumenter": [
                            ${getDokumenter(testJournalpost)}
                           ]
                          }
                        }
                    }}
                """.trimIndent(),
                    contentType = ContentType.Application.Json
                )
            }
        }
    }
}

private fun getAvsenderMottaker(testJournalpost: TestJournalPost): String {
    val avsenderMottaker = testJournalpost.avsenderMottaker ?: return ""
    return """"avsenderMottaker": {
            "id": "${avsenderMottaker.id}",
            "type": "${avsenderMottaker.type}",
            "navn": "${avsenderMottaker.navn}"
        },"""
}

private fun dokumentTilGraphqlJson(dokument: Dokument): String {
    val varianter = dokument.varianter.joinToString(",\n") { variant ->
        """
            {
                "variantformat": "${variant.variantformat.name}",
                "filtype": "${variant.filtype.name}"
            }
        """
    }
    val tittel = dokument.tittel?.let { "\"$it\"" } ?: "null"
    return """
        {
            "tittel": $tittel,
            "dokumentInfoId": "${dokument.dokumentInfoId.dokumentInfoId}",
            "brevkode": "${dokument.brevkode}",
            "dokumentvarianter": [
                $varianter
            ]
        }
    """
}

private fun getDokumenter(testJournalpost: TestJournalPost): String {
    testJournalpost.dokumenter?.let { dokumenter ->
        return dokumenter.joinToString(",\n") { dokumentTilGraphqlJson(it) }
    }

    val legeerklæring = """       
        {
            "tittel": "Legeeerklæring",
            "dokumentInfoId": "4542685451",
            "brevkode": "NAV 08-07.08",
            "dokumentvarianter": [
                {
                    "variantformat": "ORIGINAL",
                    "filtype": "JSON"
                }
            ]
        }
        """
    val søknadjson = """
        {
            "tittel": "Dokumenttittel",
            "dokumentInfoId": "4542685451",
            "brevkode": "${testJournalpost.brevkode.kode}",
            "dokumentvarianter": [
            {
                "variantformat": "ORIGINAL",
                "filtype": "JSON"
            }
            ]
        }
    """

    val klage = """       
        {
            "tittel": "Ettersendelse til klage",
            "dokumentInfoId": "4542685451",
            "brevkode": "NAVe 90-00.08 K",
            "dokumentvarianter": [
                {
                    "variantformat": "ARKIV",
                    "filtype": "PDF"
                }
            ]
        }
        """

    fun hoveddokumentMedPdfVedlegg(brevkode: String) = """ {
            "tittel": "Dokumenttittel",
            "dokumentInfoId": "45426854351",
            "brevkode": "$brevkode",
            "dokumentvarianter": [
            {
                "variantformat": "ARKIV",
                "filtype": "PDF"
            }
            ]
        },
    {
        "tittel": "Dokument2",
        "dokumentInfoId": "45426854352",
        "brevkode": null,
        "dokumentvarianter": [
        {
            "variantformat": "ARKIV",
            "filtype": "PDF"
        }
        ]
    } """

    val ensøknadogenpdf = hoveddokumentMedPdfVedlegg(Brevkoder.SØKNAD.kode)

    val erPapir = testJournalpost.kanal in listOf(
        KanalFraKodeverk.SKAN_IM,
        KanalFraKodeverk.SKAN_PEN,
        KanalFraKodeverk.SKAN_NETS
    )
    val søknadOmAapIUtlandet = """
        {
            "tittel": "Søknad om å beholde AAP under opphold i utlandet",
            "dokumentInfoId": "45426854353",
            "brevkode": "${Brevkoder.SØKNAD_OM_AAP_I_UTLANDET.kode}",
            "dokumentvarianter": [
            {
                "variantformat": "${if (erPapir) "ARKIV" else "ORIGINAL"}",
                "filtype": "${if (erPapir) "PDF" else "JSON"}"
            }
            ]
        }
    """

    if (testJournalpost.brevkode == Brevkoder.SØKNAD_OM_AAP_I_UTLANDET) {
        return søknadOmAapIUtlandet
    }

    if (testJournalpost.kanal == KanalFraKodeverk.SKAN_NETS && testJournalpost.brevkode != Brevkoder.KLAGE_ANKE) {
        return ensøknadogenpdf
    }

    return when (testJournalpost.brevkode) {
        Brevkoder.SØKNAD,
        Brevkoder.STANDARD_ETTERSENDING,
        Brevkoder.SØKNAD_OM_REISESTØNAD,
        Brevkoder.SØKNAD_OM_REISESTØNAD_ETTERSENDELSE
            -> søknadjson

        Brevkoder.LEGEERKLÆRING -> legeerklæring
        Brevkoder.KLAGE,
        Brevkoder.KLAGE_ETTERSENDELSE -> klage

        Brevkoder.KLAGE_ANKE -> hoveddokumentMedPdfVedlegg(testJournalpost.brevkode.kode)
        Brevkoder.SØKNAD_OM_AAP_I_UTLANDET -> søknadOmAapIUtlandet

        // todo, gjør også dette programmerbart
        Brevkoder.ANKE,
        Brevkoder.ANKE_ETTERSENDELSE,
        Brevkoder.BREV_UTLAND,
        Brevkoder.EGENERKLÆRING_AAP_EØS,
        Brevkoder.MELDEKORT,
        Brevkoder.MELDEKORT_KORRIGERING,
        Brevkoder.ANNEN -> ensøknadogenpdf
    }
}

private fun finnSak(testJournalpost: TestJournalPost): String {
    val fagsak = testJournalpost.fagsak
    return when {
        fagsak != null -> """{
            "fagsakId": "${fagsak.fagsakId}",
            "fagsaksystem": "${fagsak.fagsaksystem?.name}",
            "sakstype": "${fagsak.sakstype.name}"
        }"""

        else -> "null"
    }
}

private fun ingenSakerRespons() =
    """
        {
            "data": {
                "saker": []
            }
        }
    """

private fun finnBrukerId(testJournalpost: TestJournalPost) = testJournalpost.brukerId

private fun finnBrukerType(testJournalpost: TestJournalPost) = testJournalpost.brukerType

private fun finnJournalførendeEnhet(testJournalpost: TestJournalPost) =
    testJournalpost.journalførendeEnhet?.let { "\"$it\"" } ?: "null"
