package no.nav.aap.postmottak.klient.pdl

import io.micrometer.prometheusmetrics.PrometheusConfig
import io.micrometer.prometheusmetrics.PrometheusMeterRegistry
import no.nav.aap.postmottak.PrometheusProvider
import no.nav.aap.postmottak.gateway.Adressebeskyttelseskode
import no.nav.aap.postmottak.gateway.GeografiskTilknytningType
import no.nav.aap.postmottak.gateway.Gradering
import no.nav.aap.postmottak.gateway.Bostedsadresse
import no.nav.aap.postmottak.gateway.ForelderPersonopplysninger
import no.nav.aap.postmottak.gateway.ForelderUtenIdentifikator
import no.nav.aap.postmottak.gateway.Foreldreansvar
import no.nav.aap.postmottak.gateway.Navn
import no.nav.aap.postmottak.gateway.Vegadresse
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.test.Fakes
import no.nav.aap.postmottak.test.modell.TestPerson
import no.nav.aap.postmottak.test.modell.TestPersoner
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test

@Fakes
class PdlTest {
    companion object {
        @BeforeAll
        @JvmStatic
        fun beforeAll() {
            PrometheusProvider.prometheus = PrometheusMeterRegistry(PrometheusConfig.DEFAULT)
        }
    }

    @Test
    fun `Kan parse hentPersonBolk`() {
        val test = PdlGraphqlKlient().hentPersonBolk(listOf("1234"))
        assertThat(test?.size).isEqualTo(1)
    }

    @Test
    fun `Kan parse hentPerson`() {
        val test = PdlGraphqlKlient().hentFødselsdato("1234")
        assertNotNull(test)
    }

    @Test
    fun `Kan parse hentIdenter`() {
        val test = PdlGraphqlKlient().hentAlleIdenterForPerson("1234")
        assertNotNull(test)
    }

    @Test
    fun `Kan parse geografiskTilknytning`() {
        val test = PdlGraphqlKlient().hentAdressebeskyttelseOgGeolokasjon(Ident("1234"))
        assertThat(test.adressebeskyttelse).isEqualTo(listOf(Gradering(Adressebeskyttelseskode.UGRADERT)))
        assertThat(test.geografiskTilknytning?.gtType).isEqualTo(GeografiskTilknytningType.KOMMUNE)
        assertThat(test.geografiskTilknytning?.gtKommune).isEqualTo("3207")
    }

    @Test
    fun `henter gjeldende foreldreansvar også for ansvarlig uten identifikator`() {
        val forelder = TestPersoner.leggTil {}
        val ansvar = listOf(
            Foreldreansvar(
                ansvar = "felles",
                ansvarlig = forelder.aktivIdent().identifikator,
                ansvarssubjekt = null,
                ansvarligUtenIdentifikator = null
            ),
            Foreldreansvar(
                ansvar = "felles",
                ansvarlig = null,
                ansvarssubjekt = null,
                ansvarligUtenIdentifikator = ForelderUtenIdentifikator(Navn("Kari", null, "Normann"))
            ),
        )
        val barn = TestPersoner.leggTil(TestPerson(foreldreansvar = ansvar))

        assertThat(PdlGraphqlKlient().hentForeldreansvar(barn.aktivIdent().identifikator)).isEqualTo(ansvar)
    }

    @Test
    fun `manglende registrert foreldreansvar gir tom liste`() {
        val barn = TestPersoner.leggTil {}

        assertThat(PdlGraphqlKlient().hentForeldreansvar(barn.aktivIdent().identifikator)).isEmpty()
    }

    @Test
    fun `henter navn og gjeldende bostedsadresse til forelder`() {
        val navn = Navn("Kari", null, "Normann")
        val adresser = listOf(Bostedsadresse(vegadresse = Vegadresse("4", "B", "Testveien", null, "0001")))
        val forelder = TestPersoner.leggTil(TestPerson(navn = navn, bostedsadresser = adresser))

        assertThat(PdlGraphqlKlient().hentForelderPersonopplysninger(forelder.aktivIdent().identifikator))
            .isEqualTo(ForelderPersonopplysninger(listOf(navn), adresser))
    }
}
