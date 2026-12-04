package no.nav.aap.postmottak.klient.pdl

import no.nav.aap.komponenter.config.requiredConfigForKey
import no.nav.aap.komponenter.gateway.Factory
import no.nav.aap.komponenter.httpklient.httpclient.ClientConfig
import no.nav.aap.komponenter.httpklient.httpclient.Header
import no.nav.aap.komponenter.httpklient.httpclient.RestClient
import no.nav.aap.komponenter.httpklient.httpclient.post
import no.nav.aap.komponenter.httpklient.httpclient.request.PostRequest
import no.nav.aap.komponenter.httpklient.httpclient.tokenprovider.azurecc.AzureM2MTokenProvider
import no.nav.aap.postmottak.PrometheusProvider
import no.nav.aap.postmottak.gateway.ForelderPersonopplysninger
import no.nav.aap.postmottak.gateway.Foreldreansvar
import no.nav.aap.postmottak.gateway.GeografiskTilknytning
import no.nav.aap.postmottak.gateway.GeografiskTilknytningOgAdressebeskyttelse
import no.nav.aap.postmottak.gateway.Navn
import no.nav.aap.postmottak.gateway.NavnMedIdent
import no.nav.aap.postmottak.gateway.PersondataGateway
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import org.slf4j.LoggerFactory
import java.net.URI
import java.time.LocalDate

private const val BEHANDLINGSNUMMER_AAP_SAKSBEHANDLING = "B287"

class PdlGraphqlKlient : PersondataGateway {
    private val log = LoggerFactory.getLogger(javaClass)

    private val graphqlUrl = URI.create(requiredConfigForKey("INTEGRASJON_PDL_URL")).resolve("/graphql")
    private val clientConfig = ClientConfig(
        scope = requiredConfigForKey("INTEGRASJON_PDL_SCOPE"),
    )
    private val restClient = RestClient(
        config = clientConfig,
        tokenProvider = AzureM2MTokenProvider,
        responseHandler = PdlResponseHandler(),
        prometheus = PrometheusProvider.prometheus
    )

    companion object : Factory<PdlGraphqlKlient> {
        private val pdlGraphqlKlient by lazy { PdlGraphqlKlient() }
        override fun konstruer(): PdlGraphqlKlient = pdlGraphqlKlient
    }

    override fun hentPersonBolk(
        personidenter: List<String>
    ): Map<String, NavnMedIdent?>? {
        val request = PdlRequest.hentPersonBolk(personidenter)
        val response = graphqlQuery(request)
        val data = response.data?.hentPersonBolk ?: return null

        return data.associateBy(
            { it.ident },
            {
                it.person?.let { p ->
                    NavnMedIdent(
                        p.navn.firstOrNull(),
                        p.folkeregisteridentifikator.firstOrNull()?.identifikasjonsnummer
                    )
                }
            })
    }

    override fun hentFødselsdato(personident: String): LocalDate? {
        val data = hentPerson(personident)
        return data?.foedselsdato?.firstOrNull { !it.metadata.historisk }?.foedselsdato
    }

    override fun hentNavn(personident: String): Navn? {
        val data = hentPerson(personident)
        return data?.navn?.firstOrNull()
    }

    override fun hentForeldreansvar(personident: String): List<Foreldreansvar> {
        val data = graphqlQuery(PdlRequest.hentForeldreansvar(personident)).data?.hentPerson
        return checkNotNull(data?.foreldreansvar) { "Mangler foreldreansvar i svar fra PDL" }
    }

    override fun hentForelderPersonopplysninger(personident: String): ForelderPersonopplysninger {
        val data = checkNotNull(
            graphqlQuery(PdlRequest.hentForelderPersonopplysninger(personident)).data?.hentPerson
        ) { "Mangler personopplysninger for forelder i svar fra PDL" }
        return ForelderPersonopplysninger(
            checkNotNull(data.navn) { "Mangler navn i svar fra PDL" },
            checkNotNull(data.bostedsadresse) { "Mangler bostedsadresse i svar fra PDL" },
        )
    }

    private fun hentPerson(
        personident: String,

        ): HentPersonResult? {
        val request = PdlRequest.hentPerson(personident)
        val response = graphqlQuery(request)
        return response.data?.hentPerson
    }

    override fun hentGeografiskTilknytning(
        personident: String,
    ): GeografiskTilknytning? {
        val request = PdlRequest.hentGeografiskTilknytning(personident)
        val response = graphqlQuery(request)
        return response.data?.hentGeografiskTilknytning
    }

    override fun hentAdressebeskyttelseOgGeolokasjon(ident: Ident): GeografiskTilknytningOgAdressebeskyttelse {
        log.info("Henter adressebeskyttelse og geografisk tilknytning")
        val request = PdlRequest.hentAdressebeskyttelseOgGeografiskTilknytning(ident)
        val response = graphqlQuery(request)

        val data = response.data ?: error("Unexpected response from PDL: ${response.errors}")
        return GeografiskTilknytningOgAdressebeskyttelse(
            geografiskTilknytning = data.hentGeografiskTilknytning,
            adressebeskyttelse = data.hentPerson?.adressebeskyttelse.orEmpty()
        )
    }

    override fun hentAlleIdenterForPerson(ident: String): List<Ident> {
        val request = PdlRequest.hentAlleIdenterForPerson(ident)
        val response = graphqlQuery(request)

        return response.data
            ?.hentIdenter
            ?.identer
            ?.filter { it.gruppe == PdlGruppe.FOLKEREGISTERIDENT }
            ?.map { Ident(identifikator = it.ident, aktivIdent = it.historisk.not()) }
            .orEmpty()
    }

    private fun graphqlQuery(query: PdlRequest): PdlResponse {
        val request = PostRequest(
            query, additionalHeaders = listOf(
                Header("Accept", "application/json"),
                Header("TEMA", "AAP"),
                Header("Behandlingsnummer", BEHANDLINGSNUMMER_AAP_SAKSBEHANDLING)
            )
        )
        return requireNotNull(restClient.post(uri = graphqlUrl, request))
    }
}