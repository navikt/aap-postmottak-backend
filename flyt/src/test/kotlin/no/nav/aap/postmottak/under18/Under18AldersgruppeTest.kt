package no.nav.aap.postmottak.under18

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.time.LocalDate

class Under18AldersgruppeTest {
    @ParameterizedTest(name = "fødselsdato={0} -> {1}")
    @CsvSource(
        "2002-04-02, FOR_UNG",
        "2002-04-01, SAMTYKKE",
        "2002-01-02, SAMTYKKE",
        "2002-01-01, FYLT_18",
        "2003-01-01, FOR_UNG",
    )
    fun `vurderer aldersgruppen`(
        fødselsdato: LocalDate,
        forventetAldersgruppe: Under18Aldersgruppe,
    ) {
        val vurderingsdato = LocalDate.of(2020, 1, 1)
        assertThat(Under18Aldersgruppe.vurder(fødselsdato, vurderingsdato))
            .isEqualTo(forventetAldersgruppe)
    }
}
