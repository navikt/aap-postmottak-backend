package no.nav.aap.postmottak.flyt

import no.nav.aap.postmottak.forretningsflyt.behandlingstyper.Dokumentflyt
import no.nav.aap.postmottak.forretningsflyt.behandlingstyper.Fordelingflyt
import no.nav.aap.postmottak.forretningsflyt.behandlingstyper.Journalføringsflyt
import no.nav.aap.postmottak.forretningsflyt.behandlingstyper.Under18Flyt
import no.nav.aap.postmottak.kontrakt.behandling.TypeBehandling

interface BehandlingType {
    fun flyt(): BehandlingFlyt
}

fun TypeBehandling.flyt(): BehandlingFlyt = when (this) {
    TypeBehandling.Fordeling -> Fordelingflyt.flyt()
    TypeBehandling.DokumentHåndtering -> Dokumentflyt.flyt()
    TypeBehandling.Journalføring -> Journalføringsflyt.flyt()
    TypeBehandling.Under18 -> Under18Flyt.flyt()
}