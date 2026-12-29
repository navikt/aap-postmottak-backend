package no.nav.aap.postmottak

import no.nav.aap.komponenter.json.DefaultJsonMapper
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.time.LocalDate
import java.time.LocalDateTime

class SimulerJournalpostHendelseTest {
    @Test
    fun `journalpost uten valgt registreringsdato får tidspunktet for simuleringen`() {
        val før = LocalDateTime.now()
        val journalpost = registrerTestJournalpost(SimulerJournalpostHendelseRequest(journalpostId = 9876543210))

        assertThat(journalpost.mottattTid).isBetween(før, LocalDateTime.now())
    }

    @Test
    fun `journalpost får valgt registreringsdato`() {
        val request = DefaultJsonMapper.fromJson<SimulerJournalpostHendelseRequest>(
            """{"journalpostId":9876543211,"registreringsdato":"2024-02-29"}"""
        )

        val journalpost = registrerTestJournalpost(request)

        assertThat(journalpost.mottattTid.toLocalDate()).isEqualTo(LocalDate.of(2024, 2, 29))
    }
}
