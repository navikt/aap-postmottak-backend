package no.nav.aap.postmottak.test.fakes

import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule
import io.ktor.http.*
import io.ktor.serialization.jackson.*
import io.ktor.server.application.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.request.receive
import io.ktor.server.response.*
import io.ktor.server.routing.*
import no.nav.aap.postmottak.klient.gosysoppgave.FinnOppgaverResponse
import no.nav.aap.postmottak.klient.gosysoppgave.Oppgave
import no.nav.aap.postmottak.klient.gosysoppgave.OpprettOppgaveRequest
import java.util.concurrent.ConcurrentHashMap

object GosysOppgaver {
    val opprettedeOppgaver = ConcurrentHashMap<String, OpprettOppgaveRequest>()
}

class ShouldNotBeCalledException(message: String = "This endpoint should not have been called") : Exception(message)

fun Application.gosysOppgaveFake(
) {
    install(ContentNegotiation) {
        jackson {
            registerModule(JavaTimeModule())
        }
    }

    routing {
        get("/api/v1/oppgaver") {
            val journalpostId = call.parameters["journalpostId"]?.toLong()
            val testJournalpost = journalpostId?.let { TestJournalposter.hentJournalpost(it) }

            if (testJournalpost?.harEksisterendeGosysOppgave == true) {
                call.respond(FinnOppgaverResponse(listOf(Oppgave(1))))
                return@get
            }
            call.respond(FinnOppgaverResponse(emptyList()))
        }
        post("/api/v1/oppgaver") {
            val journalpostId = call.parameters["journalpostId"]?.toLong()
            val testJournalpost = journalpostId?.let { TestJournalposter.hentJournalpost(it) }

            if (testJournalpost?.harEksisterendeGosysOppgave == true) {
                throw ShouldNotBeCalledException("Dette endepunktet skal ikke ha blitt kalt ettersom det alt finnes en oppgave")
            }
            val forespørsel = call.receive<OpprettOppgaveRequest>()
            GosysOppgaver.opprettedeOppgaver[forespørsel.journalpostId] = forespørsel
            call.respond(false)
        }
        patch("/api/v1/oppgaver/{journalpostId}") {
            call.respond(HttpStatusCode.OK)
        }
    }

}
