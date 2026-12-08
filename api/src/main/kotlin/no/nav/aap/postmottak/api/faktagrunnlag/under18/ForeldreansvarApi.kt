package no.nav.aap.postmottak.api.faktagrunnlag.under18

import com.papsign.ktor.openapigen.route.path.normal.NormalOpenAPIRoute
import com.papsign.ktor.openapigen.route.response.respond
import com.papsign.ktor.openapigen.route.route
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.komponenter.httpklient.exception.UgyldigForespørselException
import no.nav.aap.komponenter.repository.RepositoryRegistry
import no.nav.aap.komponenter.server.auth.token
import no.nav.aap.postmottak.api.journalpostIdFraBehandlingResolver
import no.nav.aap.postmottak.faktagrunnlag.register.PersonRepository
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingRepository
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingsreferansePathParam
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling
import no.nav.aap.postmottak.under18.Under18Repository
import no.nav.aap.tilgang.AuthorizationParamPathConfig
import no.nav.aap.tilgang.JournalpostPathParam
import no.nav.aap.tilgang.Operasjon
import no.nav.aap.tilgang.PersonTilgangRequest
import no.nav.aap.tilgang.TilgangGateway
import no.nav.aap.tilgang.authorizedGet
import javax.sql.DataSource

internal fun NormalOpenAPIRoute.foreldreansvarApi(
    dataSource: DataSource, repositoryRegistry: RepositoryRegistry, gatewayProvider: GatewayProvider
) {
    route("/foreldreansvar") {
        authorizedGet<BehandlingsreferansePathParam, List<ForeldreansvarDto>>(
            AuthorizationParamPathConfig(
                journalpostPathParam = JournalpostPathParam(
                    "referanse",
                    journalpostIdFraBehandlingResolver(repositoryRegistry, dataSource)
                )
            )
        ) { req ->
            val person = dataSource.transaction(readOnly = true) {
                val repositories = repositoryRegistry.provider(it)
                val behandling = repositories.provide<BehandlingRepository>().hent(req)
                if (behandling.typeBehandling != TypeBehandling.Under18) {
                    throw UgyldigForespørselException("Behandlingen er ikke en Under18-behandling")
                }
                val søknadsgrunnlag = repositories.provide<Under18Repository>().hentSøknadsgrunnlag(behandling.id)
                repositories.provide<PersonRepository>().hent(søknadsgrunnlag.personId)
            }
            val brukerToken = token()
            respond(
                hentForeldreansvar(
                    person.identer().map { it.identifikator }.toSet(),
                    person.aktivIdent().identifikator,
                    gatewayProvider.provide(),
                    // Her kunne vi muligens brukt getGrunnlag à la behandlingsflyt
                    kanLesePerson = { ident ->
                        TilgangGateway.harTilgangTilPerson(
                            PersonTilgangRequest(ident, operasjon = Operasjon.SE),
                            brukerToken
                        ).tilgang
                    }
                )
            )
        }
    }
}
