package no.nav.aap.postmottak.test.fakes

import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.StudentStatus
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.SøknadStudentDto
import no.nav.aap.behandlingsflyt.kontrakt.hendelse.dokumenter.SøknadV0
import no.nav.aap.postmottak.gateway.AvsenderMottaker
import no.nav.aap.postmottak.gateway.AvsenderMottakerIdType
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.AvsenderMottaker as JournalpostAvsenderMottaker
import no.nav.aap.postmottak.gateway.BrukerIdType
import no.nav.aap.postmottak.gateway.JournalpostSak
import no.nav.aap.postmottak.gateway.Journalstatus
import no.nav.aap.postmottak.gateway.SafTilknyttetDokument
import no.nav.aap.postmottak.gateway.SafTilknyttetJournalpost
import no.nav.aap.postmottak.gateway.Sak
import no.nav.aap.postmottak.journalpostogbehandling.Ident
import no.nav.aap.postmottak.journalpostogbehandling.behandling.dokumenter.KanalFraKodeverk
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Brevkoder
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Dokument
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.DokumentInfoId
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Filtype
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Journalpost
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Person
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Variant
import no.nav.aap.postmottak.journalpostogbehandling.journalpost.Variantformat
import no.nav.aap.postmottak.kontrakt.journalpost.JournalpostId
import no.nav.aap.postmottak.test.modell.TestPerson
import no.nav.aap.postmottak.test.modell.TestPersoner
import java.time.LocalDate
import java.time.LocalDateTime
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

private val standardMottattTid = LocalDateTime.of(2020, 12, 1, 10, 0)
private val nestePapirdokumentId = AtomicLong(10_000_000_000L)

data class TestJournalPost(
    val journalpostId: Long = Random.nextLong(10_000L, 1_000_000_000L),
    // Null betyr at journalposten ikke har noen avsenderMottaker
    val avsenderMottaker: AvsenderMottaker? = AvsenderMottaker(
        id = "21345345210",
        type = AvsenderMottakerIdType.FNR,
        navn = "Test Testesen",
    ),
    // Bruker på journalposten i SAF. Kan avvike fra avsenderMottaker, f.eks. for utenlandske organisasjoner.
    val brukerId: String = "21345345210",
    val brukerType: String = "FNR",
    // Mulige verdier: https://confluence.adeo.no/spaces/BOA/pages/316396024/Tema
    val tema: String = "AAP",
    val kanal: KanalFraKodeverk = KanalFraKodeverk.NAV_NO,
    val status: Journalstatus = Journalstatus.MOTTATT,
    val fagsak: JournalpostSak? = null,
    val brevkode: Brevkoder = Brevkoder.LEGEERKLÆRING,
    val digitalSøknad: SøknadV0? = null,
    // Dokumentene på journalposten. Null betyr at et standarddokument basert på brevkode/kanal skal brukes,
    // se standardDokument().
    val dokumenter: List<Dokument>? = null,
    // Journalførende enhet på journalposten, f.eks. satt for klage-ettersendinger
    val journalførendeEnhet: String? = null,
    // Om gosys allerede har en åpen oppgave for journalposten
    val harEksisterendeGosysOppgave: Boolean = false,
    val mottattTid: LocalDateTime = standardMottattTid,
) {
    fun medFnr(ident: Ident): TestJournalPost =
        this.copy(
            avsenderMottaker = this.avsenderMottaker?.copy(id = ident.identifikator),
            brukerId = ident.identifikator
        )

    fun journalpostId(): JournalpostId {
        return JournalpostId(journalpostId)
    }

    /**
     *  Bruker feltene fra this. Person konstrueres ut fra brukerId.
     *  Som default lages ett dokument basert på brevkode med en digital (JSON) originalvariant,
     *  slik at f.eks. erDigitalLegeerklæring()/erDigitalSøknad() blir true for digitale journalposter.
     */
    fun tilJournalpost(
        tittel: String? = null,
        behandlingstema: String? = null,
        mottattDato: LocalDate = this.mottattTid.toLocalDate(),
        mottattTid: LocalDateTime? = mottattDato.atTime(this.mottattTid.toLocalTime()),
    ): Journalpost {
        return Journalpost(
            journalpostId = this.journalpostId(),
            person = Person(1, UUID.randomUUID(), listOf(Ident(this.brukerId))),
            journalførendeEnhet = this.journalførendeEnhet,
            tema = this.tema,
            behandlingstema = behandlingstema,
            tittel = tittel,
            status = this.status,
            mottattDato = mottattDato,
            mottattTid = mottattTid,
            avsenderMottaker = this.avsenderMottaker?.let {
                JournalpostAvsenderMottaker(
                    id = it.id,
                    idType = it.type?.name,
                    navn = it.navn
                )
            },
            dokumenter = this.dokumenter ?: listOf(standardDokument()),
            kanal = this.kanal,
            saksnummer = this.fagsak?.fagsakId,
            fagsystem = this.fagsak?.fagsaksystem?.name
        )
    }

    // Papirkanaler skanner inn dokumentet, så det finnes ingen digital (JSON) originalvariant da.
    private fun standardDokument(): Dokument {
        val erPapir = this.kanal in listOf(
            KanalFraKodeverk.SKAN_IM,
            KanalFraKodeverk.SKAN_PEN,
            KanalFraKodeverk.SKAN_NETS
        )
        return Dokument(
            dokumentInfoId = DokumentInfoId("1"),
            brevkode = this.brevkode.kode,
            tittel = null,
            varianter = listOf(
                Variant(
                    filtype = if (erPapir) Filtype.PDF else Filtype.JSON,
                    variantformat = Variantformat.ORIGINAL
                )
            )
        )
    }
}

class TestJournalPostBuilder {
    var journalpostId: Long? = null

    // Ident på personen journalposten skal knyttes til. Dersom denne (eller person) ikke settes
    // eksplisitt opprettes det automatisk en ny TestPerson (bl.a. slik at NomFake finner en person å svare på).
    var fnr: String? = null

    // Kan brukes i stedet for fnr dersom man trenger å beholde en referanse til TestPerson-objektet.
    var person: TestPerson? = null
    var brukerType = BrukerIdType.FNR
    var tema: String = "AAP"
    var brevkode: Brevkoder = Brevkoder.LEGEERKLÆRING
    var kanal: KanalFraKodeverk = KanalFraKodeverk.NAV_NO
    var status: Journalstatus = Journalstatus.MOTTATT
    var fagsak: JournalpostSak? = null
    var journalførendeEnhet: String? = null
    var harEksisterendeGosysOppgave: Boolean = false
    var digitalSøknad: SøknadV0? = null
    var dokumenter: List<Dokument>? = null
    var avsenderMottaker: AvsenderMottaker? = null
    var mottattTid: LocalDateTime = standardMottattTid

    fun digitalSøknad() {
        brevkode = Brevkoder.SØKNAD
        digitalSøknad = SøknadV0(
            student = SøknadStudentDto(erStudent = StudentStatus.Nei),
            yrkesskade = "nei",
            oppgitteBarn = null,
            medlemskap = null,
        )
        dokumenter = listOf(
            Dokument(
                dokumentInfoId = DokumentInfoId("1"),
                brevkode = Brevkoder.SØKNAD.kode,
                tittel = null,
                varianter = listOf(
                    Variant(
                        filtype = Filtype.JSON,
                        variantformat = Variantformat.ORIGINAL
                    )
                )
            )
        )
    }

    // Søknad om å beholde AAP under opphold i utlandet (NAV 11-03.07). Digital (NAV_NO) som standard;
    // sett kanal til en av SKAN_* etter kallet for papirvarianten.
    fun utenlandsoppholdsøknad() {
        brevkode = Brevkoder.SØKNAD_OM_AAP_I_UTLANDET
        digitalSøknad = null
        dokumenter = null
    }

    fun medUtenlandskOrgnr(orgnr: String = "999999999") {
        avsenderMottaker = null
        fnr = orgnr
        brukerType = BrukerIdType.ORGNR
    }

    fun papirsøknad() {
        kanal = KanalFraKodeverk.SKAN_NETS
        digitalSøknad = null
        brevkode = Brevkoder.SØKNAD
        dokumenter = listOf(vedlegg("Søknad").copy(brevkode = brevkode.kode), vedlegg("Vedlegg")).map {
            it.copy(dokumentInfoId = DokumentInfoId(nestePapirdokumentId.getAndIncrement().toString()))
        }
    }

    fun annetRelevantPapirdokument() {
        kanal = KanalFraKodeverk.SKAN_NETS
        brevkode = Brevkoder.ANNEN
        digitalSøknad = null
        dokumenter = listOf(
            vedlegg("Annet relevant dokument").copy(
                dokumentInfoId = DokumentInfoId(nestePapirdokumentId.getAndIncrement().toString()),
                brevkode = brevkode.kode
            )
        )
    }

    fun legeerklæring() {
        kanal = KanalFraKodeverk.SKAN_NETS
        digitalSøknad = null
        dokumenter = listOf(
            Dokument(
                dokumentInfoId = DokumentInfoId("1"),
                brevkode = Brevkoder.LEGEERKLÆRING.kode,
                tittel = null,
                varianter = listOf(
                    Variant(
                        filtype = Filtype.JSON,
                        variantformat = Variantformat.ORIGINAL
                    )
                )
            )
        )
        brevkode = Brevkoder.LEGEERKLÆRING
    }
}

object TestJournalposter {
    private val fakeJournalposter = ConcurrentHashMap<Long, TestJournalPost>()

    fun leggTil(): TestJournalPost {
        return leggTil { }
    }

    // Dersom fnr er satt eksplisitt (uten å gå via `person`) må vi likevel registrere en TestPerson
    // for identen, slik at NomFake/PdlFake finner en person å svare på for dette fødselsnummeret.
    private fun registrerTestPersonForFnr(fnr: String): Ident {
        val eksisterende = TestPersoner.hentPerson(fnr)
        if (eksisterende != null) {
            return eksisterende.aktivIdent()
        }
        val person = TestPerson(identer = setOf(Ident(fnr)))
        return TestPersoner.leggTil(person).aktivIdent()
    }

    fun leggTil(block: TestJournalPostBuilder.() -> Unit): TestJournalPost {
        val builder = TestJournalPostBuilder().apply(block)
        // For ORGNR-brukere er `fnr` egentlig et organisasjonsnummer, ikke en persons fødselsnummer,
        // så det skal ikke registreres en TestPerson for denne (brukes heller ikke av NomFake/PdlFake).
        val ident = when {
            builder.brukerType == BrukerIdType.ORGNR -> Ident(requireNotNull(builder.fnr))
            builder.fnr != null -> registrerTestPersonForFnr(builder.fnr!!)
            builder.person != null -> builder.person!!.aktivIdent()
            else -> TestPersoner.leggTil {}.aktivIdent()
        }
        val journalpost = TestJournalPost(
            journalpostId = builder.journalpostId ?: Random.nextLong(10_000L, 1_000_000_000L),
            tema = builder.tema,
            kanal = builder.kanal,
            status = builder.status,
            fagsak = builder.fagsak,
            brevkode = builder.brevkode,
            digitalSøknad = builder.digitalSøknad,
            dokumenter = builder.dokumenter,
            journalførendeEnhet = builder.journalførendeEnhet,
            harEksisterendeGosysOppgave = builder.harEksisterendeGosysOppgave,
            avsenderMottaker = builder.avsenderMottaker,
            brukerType = builder.brukerType.name,
            mottattTid = builder.mottattTid
        ).let {
            when (builder.brukerType) {
                BrukerIdType.FNR -> it.medFnr(ident)
                BrukerIdType.AKTOERID -> it.medFnr(ident).copy(brukerId = requireNotNull(TestPersoner.hentPerson(ident.identifikator)).aktørId)
                BrukerIdType.ORGNR -> it.copy(brukerId = ident.identifikator)
            }
        }
        fakeJournalposter[journalpost.journalpostId] = journalpost

        return journalpost
    }

    fun digitalSøknad(): TestJournalPost = leggTil { digitalSøknad() }

    fun papirsøknad(): TestJournalPost = leggTil { papirsøknad() }

    fun legeerklæring(): TestJournalPost = leggTil { this.legeerklæring() }

    fun hentJournalpost(journalpostId: Long): TestJournalPost? {
        return fakeJournalposter[journalpostId]
    }

    fun hentJournalposter(fnr: String): List<TestJournalPost> {
        val person = TestPersoner.hentPerson(fnr)
        return fakeJournalposter.values.filter { journalpost ->
            journalpost.brukerId == fnr || journalpost.brukerId == person?.aktørId ||
                person?.identer?.any { it.identifikator == journalpost.brukerId } == true
        }
    }

    fun oppdater(journalpost: TestJournalPost) {
        checkNotNull(fakeJournalposter.replace(journalpost.journalpostId, journalpost)) {
            "Journalpost ${journalpost.journalpostId} finnes ikke"
        }
    }

    fun hentTilknyttedeJournalposter(dokumentInfoId: DokumentInfoId): List<SafTilknyttetJournalpost> =
        fakeJournalposter.values.filter { journalpost ->
            journalpost.dokumenter?.any { it.dokumentInfoId == dokumentInfoId } == true
        }.map { journalpost ->
            SafTilknyttetJournalpost(
                journalpostId = journalpost.journalpostId.toString(),
                sak = journalpost.fagsak?.let { Sak(it.fagsakId, it.fagsaksystem?.name, it.sakstype) },
                dokumenter = requireNotNull(journalpost.dokumenter).map {
                    SafTilknyttetDokument(it.dokumentInfoId.dokumentInfoId)
                }
            )
        }
}

/**
 * Lager et hoveddokument (digitalt, ORIGINAL-variant) med gitt brevkode og tittel.
 * Nyttig for tester som trenger å sette [TestJournalPost.dokumenter] eksplisitt, f.eks. for å
 * kontrollere Journalpost.getHoveddokumenttittel()/hoveddokumentbrevkode.
 */
fun hoveddokument(brevkode: String, tittel: String): Dokument = Dokument(
    dokumentInfoId = DokumentInfoId("1"),
    brevkode = brevkode,
    tittel = tittel,
    varianter = listOf(Variant(filtype = Filtype.JSON, variantformat = Variantformat.ORIGINAL))
)

/**
 * Lager et vedlegg (arkivert PDF-variant) med gitt tittel, for bruk sammen med [hoveddokument]
 * i [TestJournalPost.dokumenter].
 */
fun vedlegg(tittel: String): Dokument = Dokument(
    dokumentInfoId = DokumentInfoId("2"),
    brevkode = "N6",
    tittel = tittel,
    varianter = listOf(Variant(filtype = Filtype.PDF, variantformat = Variantformat.ARKIV))
)
