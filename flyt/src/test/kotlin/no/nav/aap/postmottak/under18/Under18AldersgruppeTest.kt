package no.nav.aap.postmottak.under18

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDate

class Under18AldersgruppeTest {
    @ParameterizedTest(name = "fødselsdato={0}, alderssvar={1} -> {2}")
    @CsvSource(
        "2002-04-02, null, FOR_UNG",
        "2002-04-01, null, SAMTYKKE",
        "2002-01-02, null, SAMTYKKE",
        "2002-01-01, null, FYLT_18",
        "2003-01-01, true, SAMTYKKE",
        "2002-01-01, false, FYLT_18",
        nullValues = ["null"],
    )
    fun `vurderer aldersgruppen`(
        fødselsdato: LocalDate,
        fylt17ÅrOg9Måneder: Boolean?,
        forventetAldersgruppe: Under18Aldersgruppe,
    ) {
        val vurderingsdato = LocalDate.of(2020, 1, 1)
        assertThat(Under18Aldersgruppe.vurder(fødselsdato, vurderingsdato, fylt17ÅrOg9Måneder))
            .isEqualTo(forventetAldersgruppe)
    }
}
