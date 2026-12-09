package no.nav.aap.postmottak

import com.papsign.ktor.openapigen.model.info.InfoModel
import com.papsign.ktor.openapigen.route.apiRouting
import com.zaxxer.hikari.HikariDataSource
import io.ktor.server.engine.embeddedServer
import io.ktor.server.netty.Netty
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import no.nav.aap.komponenter.json.DefaultJsonMapper
import no.nav.aap.komponenter.server.auth.IdentityProvider
import no.nav.aap.komponenter.server.commonKtorModule
import no.nav.aap.postmottak.avklaringsbehov.løsning.utledSubtypes
import no.nav.aap.postmottak.klient.defaultGatewayProvider
import no.nav.aap.postmottak.repository.postgresRepositoryRegistry
import no.nav.aap.postmottak.test.FakeServers
import java.io.File

fun main() {
    FakeServers().use { fakeServers ->
        fakeServers.start()
        // Ruteregistrering trenger ingen tilkobling. Poolen starter først ved getConnection().
        HikariDataSource().use { dataSource ->
            lateinit var hentOpenApiJson: () -> String
            val server = embeddedServer(Netty, port = 0) {
                DefaultJsonMapper.objectMapper().registerSubtypes(utledSubtypes())
                hentOpenApiJson = commonKtorModule(
                    prometheus = SimpleMeterRegistry(),
                    infoModel = InfoModel(title = "AAP - Postmottak"),
                    identityProvider = IdentityProvider.ENTRA_ID,
                ).getOpenApiJSON

                val gatewayProvider = defaultGatewayProvider()
                apiRouting {
                    postmottakApi(dataSource, postgresRepositoryRegistry, gatewayProvider)
                    simulerJournalpostHendelseApi(dataSource, postgresRepositoryRegistry, gatewayProvider)
                }
            }

            try {
                server.start()
                File("../openapi.json").writeText(hentOpenApiJson())
            } finally {
                server.stop()
            }
        }
    }
}
