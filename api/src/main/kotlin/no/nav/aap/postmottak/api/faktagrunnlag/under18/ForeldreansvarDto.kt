package no.nav.aap.postmottak.api.faktagrunnlag.under18

import no.nav.aap.postmottak.gateway.Bostedsadresse
import no.nav.aap.postmottak.gateway.Navn
import no.nav.aap.postmottak.gateway.PersondataGateway

data class ForeldreansvarDto(
    val ansvar: String?,
    val navn: NavnDto?,
    val bostedsadresser: List<BostedsadresseDto>,
    val harLesetilgang: Boolean,
)

data class NavnDto(
    val fornavn: String?,
    val mellomnavn: String?,
    val etternavn: String?,
)

data class BostedsadresseDto(
    val coAdressenavn: String?,
    val vegadresse: VegadresseDto?,
    val matrikkeladresse: MatrikkeladresseDto?,
    val utenlandskAdresse: UtenlandskAdresseDto?,
    val ukjentBosted: UkjentBostedDto?,
)

data class VegadresseDto(
    val husnummer: String?,
    val husbokstav: String?,
    val adressenavn: String?,
    val tilleggsnavn: String?,
    val postnummer: String?,
)

data class MatrikkeladresseDto(
    val tilleggsnavn: String?,
    val postnummer: String?,
    val kommunenummer: String?,
)

data class UtenlandskAdresseDto(
    val adressenavnNummer: String?,
    val bygningEtasjeLeilighet: String?,
    val postboksNummerNavn: String?,
    val postkode: String?,
    val bySted: String?,
    val regionDistriktOmråde: String?,
    val landkode: String,
)

data class UkjentBostedDto(val bostedskommune: String?)

private fun Navn.tilDto() = NavnDto(fornavn, mellomnavn, etternavn)

private fun Bostedsadresse.tilDto() = BostedsadresseDto(
    coAdressenavn = coAdressenavn,
    vegadresse = vegadresse?.let {
        VegadresseDto(it.husnummer, it.husbokstav, it.adressenavn, it.tilleggsnavn, it.postnummer)
    },
    matrikkeladresse = matrikkeladresse?.let {
        MatrikkeladresseDto(it.tilleggsnavn, it.postnummer, it.kommunenummer)
    },
    utenlandskAdresse = utenlandskAdresse?.let {
        UtenlandskAdresseDto(
            it.adressenavnNummer, it.bygningEtasjeLeilighet, it.postboksNummerNavn,
            it.postkode, it.bySted, it.regionDistriktOmraade, it.landkode
        )
    },
    ukjentBosted = ukjentBosted?.let { UkjentBostedDto(it.bostedskommune) },
)

internal suspend fun hentForeldreansvar(
    personidenter: Set<String>,
    aktivIdent: String,
    persondataGateway: PersondataGateway,
    kanLesePerson: suspend (String) -> Boolean,
): List<ForeldreansvarDto> =
    persondataGateway.hentForeldreansvar(aktivIdent)
        .filter { it.ansvarssubjekt == null || it.ansvarssubjekt in personidenter }
        .map { foreldreansvar ->
            val ansvarlig = foreldreansvar.ansvarlig
            when {
                ansvarlig == null -> ForeldreansvarDto(
                    foreldreansvar.ansvar, foreldreansvar.ansvarligUtenIdentifikator?.navn?.tilDto(), emptyList(), true
                )
                !kanLesePerson(ansvarlig) -> ForeldreansvarDto(
                    foreldreansvar.ansvar, null, emptyList(), false
                )
                else -> {
                    val personopplysninger = persondataGateway.hentForelderPersonopplysninger(ansvarlig)
                    ForeldreansvarDto(
                        foreldreansvar.ansvar, personopplysninger.navn.firstOrNull()?.tilDto(),
                        personopplysninger.bostedsadresse.map { it.tilDto() }, true
                    )
                }
            }
        }
