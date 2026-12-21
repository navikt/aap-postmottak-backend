package no.nav.aap.postmottak.api.drift

import com.papsign.ktor.openapigen.route.path.normal.NormalOpenAPIRoute
import com.papsign.ktor.openapigen.route.response.respondWithStatus
import com.papsign.ktor.openapigen.route.route
import io.ktor.http.HttpStatusCode
import no.nav.aap.postmottak.kontrakt.steg.StegType
import no.nav.aap.komponenter.dbconnect.transaction
import no.nav.aap.komponenter.gateway.GatewayProvider
import no.nav.aap.komponenter.httpklient.exception.UgyldigForespørselException
import no.nav.aap.komponenter.repository.RepositoryProvider
import no.nav.aap.komponenter.repository.RepositoryRegistry
import no.nav.aap.motor.FlytJobbRepository
import no.nav.aap.motor.JobbInput
import no.nav.aap.postmottak.api.journalpostIdFraBehandlingResolver
import no.nav.aap.postmottak.flyt.FlytOrkestrator
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandling
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingRepository
import no.nav.aap.postmottak.journalpostogbehandling.behandling.Behandlingsreferanse
import no.nav.aap.postmottak.journalpostogbehandling.behandling.BehandlingsreferansePathParam
import no.nav.aap.postmottak.journalpostogbehandling.behandling.StegTilstand
import no.nav.aap.postmottak.journalpostogbehandling.flyt.StegStatus
import no.nav.aap.postmottak.journalpostogbehandling.lås.TaSkriveLåsRepository
import no.nav.aap.postmottak.kontrakt.behandling.Status
import no.nav.aap.postmottak.prosessering.ProsesserBehandlingJobbUtfører
import no.nav.aap.tilgang.AuthorizationParamPathConfig
import no.nav.aap.tilgang.JournalpostPathParam
import no.nav.aap.tilgang.Operasjon
import no.nav.aap.tilgang.authorizedPost
import org.slf4j.LoggerFactory
import javax.sql.DataSource

fun NormalOpenAPIRoute.behandlingDriftApi(
    dataSource: DataSource,
    repositoryRegistry: RepositoryRegistry,
    gatewayProvider: GatewayProvider
) {
    route("/behandling/{referanse}/kjor-fra-steg") {
        authorizedPost<BehandlingsreferansePathParam, Unit, KjorFraSteg>(
            AuthorizationParamPathConfig(
                journalpostPathParam = JournalpostPathParam(
                    "referanse",
                    journalpostIdFraBehandlingResolver(repositoryRegistry, dataSource)
                ),
                operasjon = Operasjon.DRIFTE
            )
        ) { params, request ->
            dataSource.transaction { connection ->
                val repositoryProvider = repositoryRegistry.provider(connection)
                val behandlingRepository = repositoryProvider.provide<BehandlingRepository>()
                val driftfunksjoner = Driftsfunksjoner(repositoryProvider, gatewayProvider)

                val behandling = behandlingRepository.hent(Behandlingsreferanse(params.referanse))
                driftfunksjoner.kjørFraSteg(behandling, request.steg)
            }
            respondWithStatus(HttpStatusCode.NoContent)
        }
    }

    route("/behandling/{referanse}/prosesser") {
        authorizedPost<BehandlingsreferansePathParam, Unit, Unit>(
            AuthorizationParamPathConfig(
                journalpostPathParam = JournalpostPathParam(
                    "referanse",
                    journalpostIdFraBehandlingResolver(repositoryRegistry, dataSource)
                ),
                operasjon = Operasjon.DRIFTE
            )
        ) { params, _ ->
            dataSource.transaction { connection ->
                val repositoryProvider = repositoryRegistry.provider(connection)
                val behandlingRepository = repositoryProvider.provide<BehandlingRepository>()
                val behandling = behandlingRepository.hent(Behandlingsreferanse(params.referanse))

                FlytJobbRepository(connection).leggTil(
                    JobbInput(ProsesserBehandlingJobbUtfører).forBehandling(
                        behandling.journalpostId.referanse, behandling.id.id
                    ).medCallId()
                )
            }
            respondWithStatus(HttpStatusCode.NoContent)
        }
    }
}

internal data class KjorFraSteg(val steg: StegType)
private class Driftsfunksjoner(
    private val taSkriveLåsRepository: TaSkriveLåsRepository,
    private val behandlingRepository: BehandlingRepository,
    private val flytOrkestrator: FlytOrkestrator,


) {
    constructor(repositoryProvider: RepositoryProvider, gatewayProvider: GatewayProvider) : this(
        behandlingRepository = repositoryProvider.provide(),
        taSkriveLåsRepository = repositoryProvider.provide(),
        flytOrkestrator = FlytOrkestrator(repositoryProvider, gatewayProvider)
    )


    private val log = LoggerFactory.getLogger(javaClass)

    fun kjørFraSteg(behandling: Behandling, stegType: StegType) {
        taSkriveLåsRepository.medLåstBehandling(behandling.id) { skrivelås ->
            val behandling = behandlingRepository.hent(skrivelås.id)
            
            when {
                behandling.status() != Status.UTREDES -> throw UgyldigForespørselException("kan ikke flytte steg i behandling: behandling må ha status ${Status.UTREDES}, men denne behandling har status ${behandling.status()}")

                stegType.status != Status.UTREDES -> throw UgyldigForespørselException("kan ikke flytte behandling til steg $stegType som hører til status ${stegType.status}. Kan kun flytte til steg med status ${Status.UTREDES}")

                stegType !in behandling.flyt()
                    .stegene() -> throw UgyldigForespørselException("kan ikke flytte behandling til steg $stegType, da steget ikke hører til flyten ${behandling.typeBehandling()}")

                behandling.flyt().stegComparator.compare(
                    stegType,
                    behandling.aktivtSteg()
                ) > 0 -> throw UgyldigForespørselException("kan ikke flytte behandling til steg $stegType siden steget er etter aktivt steg ${behandling.aktivtSteg()}")
            }

            log.info("setter aktivt steg fra ${behandling.aktivtSteg()} til $stegType")
            behandlingRepository.leggTilNyttAktivtSteg(
                behandling.id, StegTilstand(
                    stegType = stegType,
                    stegStatus = StegStatus.START,
                )
            )

            flytOrkestrator.prosesserBehandling(behandling.flytKontekst())
        }
    }
}