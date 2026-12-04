package no.nav.aap.postmottak.klient.pdl

import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.klient.graphql.asQuery

internal data class PdlRequest(val query: String, val variables: Variables) {
    data class Variables(val ident: String? = null, val identer: List<String>? = null)

    companion object {
        fun hentPersonBolk(personidenter: List<String>) = PdlRequest(
            query = PERSON_BOLK_QUERY.asQuery(),
            variables = Variables(identer = personidenter),
        )

        fun hentPerson(personident: String) = PdlRequest(
            query = PERSON_QUERY.asQuery(),
            variables = Variables(ident = personident),
        )

        fun hentForeldreansvar(personident: String) = PdlRequest(
            query = FORELDREANSVAR_QUERY.asQuery(),
            variables = Variables(ident = personident),
        )

        fun hentForelderPersonopplysninger(personident: String) = PdlRequest(
            query = FORELDER_PERSONOPPLYSNINGER_QUERY.asQuery(),
            variables = Variables(ident = personident),
        )

        fun hentAlleIdenterForPerson(ident: String) = PdlRequest(
            query = IDENT_QUERY.asQuery(),
            variables = Variables(ident = ident),
        )

        fun hentAdressebeskyttelseOgGeografiskTilknytning(ident: Ident) = PdlRequest(
            query = ADRESSEBESKYTTELSE_QUERY.asQuery(),
            variables = Variables(ident = ident.identifikator)
        )

        fun hentGeografiskTilknytning(ident: String) = PdlRequest(
            query = GEOGRAFISK_TILKNYTNING_QUERY.asQuery(),
            variables = Variables(ident = ident)
        )
    }
}


val PERSON_BOLK_QUERY = $$"""
    query($identer: [ID!]!) {
        hentPersonBolk(identer: $identer) {
            ident,
                person {
                    navn(historikk: false) {
                        fornavn
                        mellomnavn
                        etternavn
                    },
                    folkeregisteridentifikator(historikk: false) {
                        identifikasjonsnummer
                    }
                },
            code
        }
    }
""".trimIndent()

val PERSON_QUERY = $$"""
    query($ident: ID!) {
        hentPerson(ident: $ident) {
             navn(historikk: false) {
                fornavn
                mellomnavn
                etternavn
            },
            foedselsdato {
                foedselsdato
                metadata {
                    historisk
                }
            }
        }
    }
""".trimIndent()

val IDENT_QUERY = $$"""
    query($ident: ID!) {
        hentIdenter(ident: $ident, historikk: true) {
            identer {
                ident,
                historisk,
                gruppe
            }
        }
    }
""".trimIndent()

val ADRESSEBESKYTTELSE_QUERY = $$"""
     query($ident: ID!) {
      hentPerson(ident: $ident) {
        adressebeskyttelse(historikk: false) {
          gradering
        }
      },
    
      hentGeografiskTilknytning(ident: $ident) {
        gtType
        gtKommune
        gtBydel
        gtLand
      }
    }   
""".trimIndent()

val GEOGRAFISK_TILKNYTNING_QUERY = $$"""
    query($ident: ID!) {
        hentGeografiskTilknytning(ident: $ident) {
            gtType
            gtKommune
            gtBydel
            gtLand
        }
}
""".trimIndent()

val FORELDREANSVAR_QUERY = $$"""
    query($ident: ID!) {
        hentPerson(ident: $ident) {
            foreldreansvar(historikk: false) {
                ansvar
                ansvarlig
                ansvarssubjekt
                ansvarligUtenIdentifikator {
                    navn {
                        fornavn
                        mellomnavn
                        etternavn
                    }
                }
            }
        }
    }
""".trimIndent()

val FORELDER_PERSONOPPLYSNINGER_QUERY = $$"""
    query($ident: ID!) {
        hentPerson(ident: $ident) {
            navn(historikk: false) {
                fornavn
                mellomnavn
                etternavn
            }
            bostedsadresse(historikk: false) {
                coAdressenavn
                vegadresse {
                    husnummer
                    husbokstav
                    adressenavn
                    tilleggsnavn
                    postnummer
                }
                matrikkeladresse {
                    tilleggsnavn
                    postnummer
                    kommunenummer
                }
                utenlandskAdresse {
                    adressenavnNummer
                    bygningEtasjeLeilighet
                    postboksNummerNavn
                    postkode
                    bySted
                    regionDistriktOmraade
                    landkode
                }
                ukjentBosted {
                    bostedskommune
                }
            }
        }
    }
""".trimIndent()