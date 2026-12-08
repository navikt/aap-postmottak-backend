package no.nav.aap.postmottak.gateway

data class Foreldreansvar(
    val ansvar: String?,
    val ansvarlig: String?,
    val ansvarssubjekt: String?,
    val ansvarligUtenIdentifikator: ForelderUtenIdentifikator?,
)

data class ForelderUtenIdentifikator(val navn: Navn?)

data class ForelderPersonopplysninger(
    val navn: List<Navn>,
    val bostedsadresse: List<Bostedsadresse>,
)

data class Bostedsadresse(
    val coAdressenavn: String? = null,
    val vegadresse: Vegadresse? = null,
    val matrikkeladresse: Matrikkeladresse? = null,
    val utenlandskAdresse: UtenlandskAdresse? = null,
    val ukjentBosted: UkjentBosted? = null,
)

data class Vegadresse(
    val husnummer: String?,
    val husbokstav: String?,
    val adressenavn: String?,
    val tilleggsnavn: String?,
    val postnummer: String?,
)

data class Matrikkeladresse(val tilleggsnavn: String?, val postnummer: String?, val kommunenummer: String?)

data class UtenlandskAdresse(
    val adressenavnNummer: String?,
    val bygningEtasjeLeilighet: String?,
    val postboksNummerNavn: String?,
    val postkode: String?,
    val bySted: String?,
    val regionDistriktOmraade: String?,
    val landkode: String,
)

data class UkjentBosted(val bostedskommune: String?)
