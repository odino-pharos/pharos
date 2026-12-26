package com.pharosapp.pharos.motore30

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.max
import kotlin.math.sqrt

enum class Etichetta { VEICOLO, NON_VEICOLO, NESSUNA }

data class FixGps(
    val affidabile: Boolean,
    val velocitaMs: Double,
    val spostamentoCoerente: Boolean
)

object ConfermaSpostamento {

    fun oltreIncertezza(distanzaM: Double, accPrecedenteM: Double, accOraM: Double): Boolean {
        if (!distanzaM.isFinite() || !accPrecedenteM.isFinite() || !accOraM.isFinite()) return false
        if (accPrecedenteM < 0.0 || accOraM < 0.0) return false
        return distanzaM > (accPrecedenteM + accOraM)
    }

    fun spostamentoAccumulatoConfermato(
        distanzaAccumulataM: Double, accRiferimentoM: Double, accOraM: Double
    ): Boolean = oltreIncertezza(distanzaAccumulataM, accRiferimentoM, accOraM)

    fun pertinente(oraMs: Long, istanteConfermaMs: Long, sottofinestraMs: Long): Boolean {
        if (istanteConfermaMs <= 0L) return false
        val eta = oraMs - istanteConfermaMs
        return eta >= 0L && eta <= sottofinestraMs
    }
}

enum class Maturita { IMMATURO, PARZIALE, MATURO }

data class Diagnosi(
    val numerosita: Boolean,
    val separazione: Boolean,
    val copertura: Boolean,

    val replicazione: Boolean,
    val smentiteEccessive: Boolean,
    val livello: Maturita,
    val contesti: Int,
    val contestoAttivo: Int
)

object Etichettatore {

    const val V_VEICOLO_MS = 5.0

    const val V_NON_VEICOLO_MS = 2.5

    const val RETRO_MS = 20_000L

    const val VIBRAZIONE_DA_FERMO = 2.5

    fun daVibrazione(rapportoVibrazione: Double): Boolean =
        rapportoVibrazione < VIBRAZIONE_DA_FERMO

    fun etichetta(fix: FixGps?, rapportoVibrazione: Double): Etichetta {

        if (rapportoVibrazione < VIBRAZIONE_DA_FERMO) return Etichetta.NON_VEICOLO
        if (fix == null || !fix.affidabile) return Etichetta.NESSUNA
        if (!fix.spostamentoCoerente) return Etichetta.NESSUNA
        if (fix.velocitaMs > V_VEICOLO_MS) return Etichetta.VEICOLO

        return Etichetta.NESSUNA
    }

    fun lentezzaOsservata(fix: FixGps?, rapportoVibrazione: Double): Boolean =
        rapportoVibrazione < VIBRAZIONE_DA_FERMO ||
            (fix != null && fix.affidabile && fix.spostamentoCoerente && fix.velocitaMs < V_NON_VEICOLO_MS)
}

class Stima(var mu: Double, var sigma: Double, var nPasso: Double, val replica: Replica = Replica()) {
    fun aggiorna(x: Double) {
        nPasso += 1.0
        val scarto = x - mu
        val passoLibero = scarto / nPasso
        val limite = sigma / 5.0
        mu += passoLibero.coerceIn(-limite, limite)
        val v = sigma * sigma
        sigma = sqrt(v + (scarto * scarto - v) / nPasso)
    }

    fun oblia(dtMs: Double) {
        nPasso *= exp(-dtMs / Leggi.T_MODELLO_MS)
        if (nPasso < 1.0) nPasso = 1.0
        replica.oblia(dtMs)
    }

    fun copia(): Stima = Stima(mu, sigma, nPasso, replica.copia())

    fun incorpora(altra: Stima) {
        val na = nPasso; val nb = altra.nPasso
        val n = na + nb
        if (n <= 0.0) return
        val m = (na * mu + nb * altra.mu) / n
        val v = (na * (sigma * sigma + (mu - m) * (mu - m)) + nb * (altra.sigma * altra.sigma + (altra.mu - m) * (altra.mu - m))) / n
        mu = m; sigma = sqrt(v); nPasso = n
        replica.incorpora(altra.replica)
    }
}

class FamigliaAppresa(val v: Stima, val n: Stima) {
    constructor(muV: Double, sV: Double, muN: Double, sN: Double) :
        this(Stima(muV, sV, 1.0), Stima(muN, sN, 1.0))

    fun dPrimo(): Double {
        val den = sqrt((v.sigma * v.sigma + n.sigma * n.sigma) / 2.0)
        return if (den <= 0.0) 0.0 else abs(n.mu - v.mu) / den
    }

    fun numerosa(): Boolean =
        v.replica.nInfoStimata >= Leggi.N_ZERO && n.replica.nInfoStimata >= Leggi.N_ZERO

    fun separataClassica(): Boolean = dPrimo() >= Leggi.D_PRIMO_ZERO

    fun replicataNota(): Boolean = v.replica.tau2() != null && n.replica.tau2() != null

    fun dPrimoPredittivo(): Double? = Separazione.dPrimoPredittivo(v.replica, n.replica)

    fun validata(): Boolean {
        if (!numerosa()) return false
        val d = dPrimoPredittivo() ?: return false
        return d >= Leggi.D_PRIMO_ZERO
    }

    fun istantanea() = ModelloFamiglia(
        muV = v.mu, sigmaV = v.sigma, nV = v.nPasso,
        muN = n.mu, sigmaN = n.sigma, nN = n.nPasso,
        validata = validata()
    )

    fun copia(): FamigliaAppresa = FamigliaAppresa(v.copia(), n.copia())
}

data class DiagnosticaFamiglia(
    val nV: Double, val nN: Double, val dPrimo: Double,
    val nInfoV: Double = Double.NaN, val nInfoN: Double = Double.NaN,
    val dPrimoPred: Double? = null, val kV: Int = 0, val kN: Int = 0
)

enum class OrigineContesto { INIZIALE, MIGRATO, NATO }

class Contesto(
    val id: Int,
    val fam: LinkedHashMap<Famiglia, FamigliaAppresa>,
    var origine: OrigineContesto,
    var inProva: Boolean = false,
    var precedente: Int = -1
) {
    fun modello() = Modello(fam.mapValues { it.value.istantanea() })

    fun vuoto(): Boolean = fam.values.all { it.v.nPasso <= 1.0 && it.n.nPasso <= 1.0 }

    fun nInfoV(): Double = fam.values.maxOfOrNull { it.v.replica.nInfoStimata } ?: 0.0

    fun copia(): Contesto = Contesto(id,
        fam.entries.associateTo(LinkedHashMap()) { it.key to it.value.copia() },
        origine, inProva, precedente)

    companion object {
        fun daSemi(id: Int, semi: Map<Famiglia, DoubleArray>, origine: OrigineContesto): Contesto =
            Contesto(id, Famiglia.values().filter { semi.containsKey(it) }.associateWithTo(LinkedHashMap()) {
                val s = semi.getValue(it); FamigliaAppresa(s[0], s[1], s[2], s[3])
            }, origine)
    }
}

enum class TipoPeriodo { INTERVALLO, TRAGITTO }

data class ChiaveSerie(val contesto: Int, val famiglia: Famiglia, val veicolo: Boolean)

class SerieCrescente {
    private var a = DoubleArray(64)
    var n = 0
        private set
    fun aggiungi(x: Double) {
        if (n == a.size) a = a.copyOf(a.size * 2)
        a[n++] = x
    }
    fun valori(): DoubleArray = a.copyOf(n)
}

class RiepilogoPeriodo(
    val id: Long,
    val tipo: TipoPeriodo,
    val tInizioMs: Long,
    val tFineMs: Long,
    val contestoAllApertura: Int,
    val serie: Map<ChiaveSerie, RiassuntoSerie?>,

    val parlato: Int,
    val contraddizioni: Int,
    val motivoChiusura: String
)

class GestorePeriodi(private var prossimoId: Long = 1L) {
    var tipo: TipoPeriodo = TipoPeriodo.INTERVALLO
        private set
    var id: Long = 0L
        private set
    var tInizioMs: Long? = null
        private set
    var contestoAllApertura: Int = 0
        private set
    private val serie = HashMap<ChiaveSerie, SerieCrescente>()
    private var parlato = 0
    private var contraddizioni = 0

    init { id = prossimoId++ }

    companion object { const val DURATA_MAX_MS = 24L * 3_600_000L }

    fun confine(tMs: Long, et: Etichetta): String? {
        val t0 = tInizioMs ?: return null
        if (tipo == TipoPeriodo.INTERVALLO && et == Etichetta.VEICOLO) return "prima etichetta V"
        if (tMs - t0 >= DURATA_MAX_MS) return "24 ore"
        return null
    }

    fun tocca(tMs: Long, contestoAttivo: Int) {
        val t0 = tInizioMs
        if (t0 == null || tMs < t0) { tInizioMs = tMs; if (t0 == null) contestoAllApertura = contestoAttivo }
    }

    fun chiudiEApri(tMs: Long, prossimo: TipoPeriodo, contestoAttivo: Int, motivo: String): RiepilogoPeriodo {
        val r = RiepilogoPeriodo(
            id = id, tipo = tipo, tInizioMs = tInizioMs ?: tMs, tFineMs = tMs,
            contestoAllApertura = contestoAllApertura,
            serie = serie.mapValues { RiassuntoSerie.da(it.value.valori()) },
            parlato = parlato, contraddizioni = contraddizioni, motivoChiusura = motivo)
        serie.clear(); parlato = 0; contraddizioni = 0
        tipo = prossimo; id = prossimoId++; tInizioMs = tMs; contestoAllApertura = contestoAttivo
        return r
    }

    fun registra(chiave: ChiaveSerie, x: Double) {
        if (!x.isFinite()) return
        serie.getOrPut(chiave) { SerieCrescente() }.aggiungi(x)
    }

    fun registraVerifica(et: Etichetta, stato: Stato) {
        val parla = stato == Stato.VEICOLO || stato == Stato.NON_VEICOLO
        if (!parla) return
        if (tipo == TipoPeriodo.TRAGITTO && et == Etichetta.VEICOLO) {
            parlato++; if (stato == Stato.NON_VEICOLO) contraddizioni++
        } else if (tipo == TipoPeriodo.INTERVALLO && et == Etichetta.NON_VEICOLO) {
            parlato++; if (stato == Stato.VEICOLO) contraddizioni++
        }
    }

    fun finestreInSerie(): Int = serie.values.sumOf { it.n }
}

class Blocco(val periodo: Long, val contestoAttivo: Int) {
    val finestre = ArrayList<Campione>()
    val distanzeAttivo = SerieCrescente()

    val conteggi = HashMap<Int, IntArray>()
    var ultimaDecisione: DecisioneBlocco? = null

    fun quota(ctx: Contesto): QuotaContesto {
        val c = conteggi[ctx.id] ?: intArrayOf(0, 0)
        return QuotaContesto(ctx.id, c[0], c[1], ctx.nInfoV())
    }
    fun ess(): Double = Informazione.ess(distanzeAttivo.valori())
}

class EsitoOsservazione(val etichetta: Etichetta, val eventi: List<String>, val salvare: Boolean)

class Testimoni(val wifiNonVeicolo: Boolean = false, val passi: Int = -1, val durataMs: Long = -1L,
                val camminoLegge: Boolean = false, val pedalata: Boolean = false,

                val tragittoAperto: Boolean = false) {
    fun cammino(): Boolean = com.pharosapp.pharos.logic.LeggePassi.testimoniaCammino(passi, durataMs)
    companion object { val NESSUNO = Testimoni() }
}

const val CTX_MOTO = -1

class Apprendimento(semi: Map<Famiglia, DoubleArray>) {
    private val semiIniziali = semi
    private val contesti = ArrayList<Contesto>()
    private var attivo = 0
    private val coda = ArrayList<Pair<Campione, Long>>()
    private var tPrecMs: Long? = null
    private val candidataALong = FamigliaAppresa(0.0, 1.0, 0.0, 1.0)
    private var dtObliato: Double = 0.0
    private var finestreTotali = 0
    private var finestreInDominio = 0
    private var esiti = EsitiRecenti()
    private var periodi = GestorePeriodi()
    private var blocco: Blocco? = null
    private val eventi = ArrayList<String>()
    private var salvare = false

    val validazione = ValidazioneV4()

    private val cammini = ArrayDeque<Long>()

    var maestroScartate = 0
        private set

    private val nMoto = LinkedHashMap<Famiglia, Stima>()

    var ultimaFonteMoto: String? = null
        private set

    private fun nMotoDaSemi(f: Famiglia): Stima? = semiIniziali[f]?.let { Stima(it[2], it[3], 1.0) }

    init {
        contesti.add(Contesto.daSemi(0, semi, OrigineContesto.INIZIALE))
        for (f in Famiglia.values()) nMotoDaSemi(f)?.let { nMoto[f] = it }
    }

    fun modello(): Modello = contesti[attivo].modello()
    private fun corrente() = contesti[attivo]
    val contestoAttivo: Int get() = attivo
    val periodoCorrente: Long get() = periodi.id
    val tipoPeriodo: TipoPeriodo get() = periodi.tipo

    private fun voce(f: Famiglia, c: Campione): Double = when (f) {
        Famiglia.R -> (c.imbAmp + c.wPerpAmp) / 2.0
        Famiglia.A -> c.wTot
        Famiglia.LAT -> Scala.log10(c.latMed, Scala.EPS_LAT)
        Famiglia.T -> c.periodicita
        Famiglia.V -> c.stabilitaVibrazione
    }

    fun valoriGrezzi(c: Campione): Map<Famiglia, Double> = Famiglia.values().associateWith { voce(it, c) }

    fun compatibilita(ctx: Contesto, c: Campione): Pair<Compatibilita, Double> {
        var d2 = 0.0
        var gradi = 0

        val soloValidate = ctx.fam.values.any { it.validata() }
        for ((f, fa) in ctx.fam) {
            if (soloValidate) { if (!fa.validata()) continue }
            else if (fa.v.replica.nInfoStimata < Leggi.N_ZERO) continue
            val x = voce(f, c)
            if (!x.isFinite()) continue
            val sp = max(fa.v.sigma, Leggi.RISOLUZIONE_MINIMA) * sqrt(1.0 + 1.0 / max(fa.v.nPasso, 1.0))
            val z = (x - fa.v.mu) / sp
            if (!z.isFinite()) continue
            d2 += z * z
            gradi++
        }
        if (gradi == 0) return Compatibilita.NON_GIUDICABILE to Double.NaN
        val d = sqrt(d2)
        return (if (d <= sqrt(Leggi.dMax2(gradi))) Compatibilita.DENTRO else Compatibilita.FUORI) to d
    }

    fun osserva(c: Campione, fix: FixGps?, verdetto: Verdetto,
                testimoni: Testimoni = Testimoni.NESSUNO): EsitoOsservazione {
        eventi.clear(); salvare = false
        val dt = (c.tMs - (tPrecMs ?: c.tMs)).toDouble()
        tPrecMs = c.tMs
        if (dt > 0.0) {
            dtObliato += dt
            val bloccoOblio = 24.0 * 3600.0 * 1000.0
            if (dtObliato >= bloccoOblio) {
                for (fa in corrente().fam.values) { fa.v.oblia(dtObliato); fa.n.oblia(dtObliato) }
                for (st in nMoto.values) st.oblia(dtObliato)
                candidataALong.v.oblia(dtObliato); candidataALong.n.oblia(dtObliato)
                dtObliato = 0.0
            }
        }

        if (verdetto.stato != Stato.RIPOSO) {
            finestreTotali++
            if (verdetto.motivo != Motivo.FUORI_DOMINIO) finestreInDominio++
        }

        val et0 = Etichettatore.etichetta(fix, c.rapportoVibrazione)
        val lento = Etichettatore.lentezzaOsservata(fix, c.rapportoVibrazione)

        val et1 = when {
            testimoni.pedalata && et0 == Etichetta.VEICOLO -> Etichetta.NESSUNA
            et0 == Etichetta.NESSUNA && testimoni.camminoLegge && !testimoni.pedalata -> Etichetta.NON_VEICOLO
            else -> et0
        }

        val et = if (testimoni.tragittoAperto && et1 == Etichetta.NON_VEICOLO) Etichetta.NESSUNA else et1
        if (testimoni.camminoLegge && !testimoni.pedalata) {
            cammini.addLast(c.tMs)
            while (cammini.size > CAMMINI_MAX) cammini.removeFirst()
        }

        periodi.tocca(c.tMs, attivo)
        val motivoConfine = periodi.confine(c.tMs, et)
        if (motivoConfine != null) {
            val prossimo = if (periodi.tipo == TipoPeriodo.INTERVALLO && et == Etichetta.VEICOLO)
                TipoPeriodo.TRAGITTO else TipoPeriodo.INTERVALLO
            chiudiPeriodo(c.tMs, prossimo, motivoConfine)
        }
        periodi.registraVerifica(et, verdetto.stato)

        val daVibra = Etichettatore.daVibrazione(c.rapportoVibrazione)
        when (et) {

            Etichetta.NESSUNA -> if (lento) coda.clear() else if (!testimoni.pedalata) coda.add(c to c.tMs)
            Etichetta.VEICOLO -> {
                val soglia = c.tMs - Etichettatore.RETRO_MS
                for ((vecchio, t) in coda) if (t >= soglia) {
                    imparaV(vecchio)
                    imparaCandidata(vecchio, true)
                }
                coda.clear()
                imparaV(c)
                imparaCandidata(c, true)
            }
            Etichetta.NON_VEICOLO -> {
                coda.clear()
                imparaN(c, daVibra)
                imparaCandidata(c, false)
            }
        }
        if (coda.size > 64) coda.subList(0, coda.size - 64).clear()

        val gpsUsabile = fix != null && fix.affidabile && fix.spostamentoCoerente
        val gpsVeicolo = gpsUsabile && fix!!.velocitaMs > Etichettatore.V_VEICOLO_MS
        val inMoto = c.wTot.isFinite() && c.wTot > 0.0

        val fonte = when {
            gpsVeicolo || et == Etichetta.VEICOLO || !inMoto -> null
            testimoni.wifiNonVeicolo -> "wifi"
            testimoni.camminoLegge && !testimoni.pedalata -> "cammino"
            testimoni.cammino() -> "passi"
            else -> null
        }
        ultimaFonteMoto = fonte
        if (fonte != null) imparaNMoto(c)

        if (verdetto.stato == Stato.RIPOSO) eventi.addAll(validazione.valutaInSospeso(::vecchioCriterio))
        return EsitoOsservazione(et, eventi.toList(), salvare)
    }

    private fun vecchioCriterio(ctx: Int, f: Famiglia): ValidazioneV4.Vecchio? {
        val fa = contesti.getOrNull(ctx)?.fam?.get(f) ?: return null
        return ValidazioneV4.Vecchio(fa.validata(), fa.dPrimoPredittivo())
    }

    companion object {

        const val CAMMINI_MAX = 1800
    }

    fun insegnaNonVeicolo(daMs: Long, aMs: Long): Int {
        var n = 0

        val camminoNelTratto = cammini.any { it in daMs..aMs }
        if (!camminoNelTratto) {
            var scartate = 0
            val it0 = coda.iterator()
            while (it0.hasNext()) { val (_, t) = it0.next(); if (t in daMs..aMs) { it0.remove(); scartate++ } }
            maestroScartate = scartate
            return 0
        }
        maestroScartate = 0
        val it = coda.iterator()
        while (it.hasNext()) {
            val (c, t) = it.next()
            if (t < daMs || t > aMs) continue
            imparaN(c, Etichettatore.daVibrazione(c.rapportoVibrazione))
            imparaCandidata(c, false)
            if (c.wTot.isFinite() && c.wTot > 0.0) imparaNMoto(c)
            it.remove(); n++
        }
        return n
    }

    private fun imparaNMoto(c: Campione) {
        for ((f, st) in nMoto) {
            val x = voce(f, c)
            if (!x.isFinite()) continue
            st.aggiorna(x)
            registraSerie(ChiaveSerie(CTX_MOTO, f, false), x)
            sporco = true
        }
    }

    fun famigliaControMoto(ctx: Contesto, f: Famiglia): FamigliaAppresa? {
        val fa = ctx.fam[f] ?: return null
        val nm = nMoto[f] ?: return null
        return FamigliaAppresa(fa.v, nm)
    }

    fun fineGuardiano(tMs: Long): EsitoOsservazione {
        eventi.clear(); salvare = false
        if (periodi.tipo == TipoPeriodo.TRAGITTO) chiudiPeriodo(tMs, TipoPeriodo.INTERVALLO, "fine del Guardiano")
        fondiDuplicati()
        eventi.addAll(validazione.valutaInSospeso(::vecchioCriterio))
        return EsitoOsservazione(Etichetta.NESSUNA, eventi.toList(), salvare)
    }

    fun fondiDuplicati(): Int {
        if (blocco != null) return 0
        var fusi = 0
        var cambiato = true
        while (cambiato) {
            cambiato = false
            loop@ for (i in 0 until contesti.size) for (j in i + 1 until contesti.size) {
                val a = contesti[i]; val b = contesti[j]
                if (a.vuoto() || b.vuoto() || a.inProva || b.inProva) continue
                val comuni = a.fam.keys.filter { a.fam.getValue(it).numerosa() && b.fam.getValue(it).numerosa() }
                if (comuni.size < 2) continue
                var distinti = false
                val dettaglio = StringBuilder()
                for (f in comuni) {
                    val sa = a.fam.getValue(f).v; val sb = b.fam.getValue(f).v
                    val sp = sqrt((sa.sigma * sa.sigma + sb.sigma * sb.sigma) / 2.0)
                    val d = if (sp > 0.0) abs(sa.mu - sb.mu) / sp else Double.POSITIVE_INFINITY
                    dettaglio.append(" ${f.name}=${"%.2f".format(java.util.Locale.US, d)}")
                    if (d >= Leggi.D_PRIMO_ZERO) { distinti = true; break }
                }
                if (distinti) continue
                for ((f, fa) in a.fam) {
                    val fb = b.fam.getValue(f)
                    fa.v.incorpora(fb.v)
                    if (fb.n.nPasso > fa.n.nPasso) {
                        fa.n.mu = fb.n.mu; fa.n.sigma = fb.n.sigma; fa.n.nPasso = fb.n.nPasso

                        if (fb.n.replica.k > fa.n.replica.k) {
                            fa.n.replica.sw = fb.n.replica.sw; fa.n.replica.sw2 = fb.n.replica.sw2
                            fa.n.replica.swx = fb.n.replica.swx; fa.n.replica.swx2 = fb.n.replica.swx2
                            fa.n.replica.k = fb.n.replica.k; fa.n.replica.sv = fb.n.replica.sv; fa.n.replica.snu = fb.n.replica.snu
                        }
                    }
                }
                validazione.fondi(b.id, a.id)
                val vuoto = Contesto.daSemi(b.id, semiIniziali, OrigineContesto.MIGRATO)
                b.fam.clear(); b.fam.putAll(vuoto.fam)
                b.inProva = false; b.precedente = -1
                for (c in contesti) if (c.precedente == b.id) c.precedente = a.id
                if (attivo == b.id) attivo = a.id
                eventi.add("FUSIONE CONTESTI: il contesto ${b.id} e' indistinguibile dal ${a.id} (d′$dettaglio < ${Leggi.D_PRIMO_ZERO}) → fuso nel ${a.id}; attivo=$attivo")
                salvare = true; sporco = true
                fusi++; cambiato = true
                break@loop
            }
        }
        return fusi
    }

    private fun imparaCandidata(c: Campione, veicolo: Boolean) {
        val x = c.osservate["aLong"] ?: return
        if (!x.isFinite()) return
        if (veicolo) candidataALong.v.aggiorna(x) else candidataALong.n.aggiorna(x)
    }

    @Volatile var sporco: Boolean = false
        private set
    fun confermaSalvato() { sporco = false }

    private fun registraSerie(k: ChiaveSerie, x: Double) {
        periodi.registra(k, x)
        if (k.contesto != CTX_MOTO) validazione.registra(k.contesto, k.famiglia, k.veicolo, x)
    }

    private fun imparaN(c: Campione, etichettaDaVibrazione: Boolean) {
        val ctx = corrente()
        for ((f, fa) in ctx.fam) {
            if (etichettaDaVibrazione && f == Famiglia.V) continue
            val x = voce(f, c)
            if (!x.isFinite()) continue
            fa.n.aggiorna(x)
            registraSerie(ChiaveSerie(ctx.id, f, false), x)
            sporco = true
        }
    }

    private fun imparaVIn(ctx: Contesto, c: Campione) {
        for ((f, fa) in ctx.fam) {
            val x = voce(f, c)
            if (!x.isFinite()) continue
            fa.v.aggiorna(x)
            registraSerie(ChiaveSerie(ctx.id, f, true), x)
            sporco = true
        }
    }

    private fun imparaV(c: Campione) {
        val b = blocco
        if (b == null) {
            val (comp, _) = compatibilita(corrente(), c)
            if (comp == Compatibilita.FUORI) {
                val nuovo = Blocco(periodi.id, attivo)
                blocco = nuovo
                eventi.add("BLOCCO APERTO: finestra V fuori dal contesto attivo $attivo (periodo ${periodi.id})")
                aggiungiAlBlocco(nuovo, c)
                valutaBlocco(nuovo, finePeriodo = false)
            } else {
                imparaVIn(corrente(), c)
            }
        } else {
            aggiungiAlBlocco(b, c)
            valutaBlocco(b, finePeriodo = false)
        }
    }

    private fun aggiungiAlBlocco(b: Blocco, c: Campione) {
        b.finestre.add(c)
        for (ctx in contesti) {
            val (comp, d) = compatibilita(ctx, c)
            if (comp == Compatibilita.NON_GIUDICABILE) continue
            val cnt = b.conteggi.getOrPut(ctx.id) { intArrayOf(0, 0) }
            if (comp == Compatibilita.DENTRO) cnt[0]++ else cnt[1]++
            if (ctx.id == b.contestoAttivo) b.distanzeAttivo.aggiungi(d)
        }
    }

    private fun valutaBlocco(b: Blocco, finePeriodo: Boolean) {
        val att = contesti[b.contestoAttivo]
        val altri = contesti.filter { it.id != b.contestoAttivo }.map { b.quota(it) }
        val ess = b.ess()
        val d = RegolaBlocco.decidi(b.quota(att), altri, ess, finePeriodo)
        b.ultimaDecisione = d

        if ((d.esito == EsitoBlocco.RITORNO || d.esito == EsitoBlocco.NASCITA) && att.inProva &&
            att.precedente in contesti.indices && att.precedente != att.id && !contesti[att.precedente].inProva) {
            val p = att.precedente
            att.inProva = false
            attivo = p
            eventi.add("CONTESTO SMENTITO dal blocco V del suo tragitto di prova: ${att.id} → torno a $p · " +
                "${d.motivazione} · ESS=${fmt(ess)}")
            salvare = true
            val nuovo = Blocco(b.periodo, p)
            for (x in b.finestre) aggiungiAlBlocco(nuovo, x)
            blocco = nuovo
            valutaBlocco(nuovo, finePeriodo)
            return
        }
        val dettaglio = "ESS=${fmt(ess)} finestre=${b.finestre.size} " +
            contesti.joinToString(" ") { q -> val qq = b.quota(q); "ctx${q.id}:${qq.dentro}/${qq.fuori}" }
        when (d.esito) {
            EsitoBlocco.ATTESA -> Unit
            EsitoBlocco.SCIOLTO -> {
                for (x in b.finestre) imparaVIn(att, x)
                blocco = null
                eventi.add("BLOCCO SCIOLTO: ${d.motivazione} · $dettaglio")
            }
            EsitoBlocco.SCARTATO -> {
                blocco = null
                eventi.add("BLOCCO SCARTATO: ${d.motivazione} · $dettaglio")
            }
            EsitoBlocco.RITORNO -> {
                val nuovo = contesti[d.contesto!!]
                entraInProva(nuovo)
                for (x in b.finestre) imparaVIn(nuovo, x)
                blocco = null
                salvare = true
                eventi.add("CONTESTO RITORNO → ${nuovo.id}: ${d.motivazione} · $dettaglio")
            }
            EsitoBlocco.NASCITA -> {
                val nuovo = Contesto.daSemi(contesti.size, semiIniziali, OrigineContesto.NATO)

                for ((f, fa) in nuovo.fam) {
                    val da = att.fam[f] ?: continue
                    val nCopia = da.n.copia()
                    nuovo.fam[f] = FamigliaAppresa(fa.v, nCopia)
                }
                contesti.add(nuovo)
                entraInProva(nuovo)
                for (x in b.finestre) imparaVIn(nuovo, x)
                blocco = null
                salvare = true
                eventi.add("CONTESTO NASCITA → ${nuovo.id} (N ereditata da ${att.id}): ${d.motivazione} · $dettaglio")
            }
        }
    }

    private fun entraInProva(nuovo: Contesto) {
        val cur = corrente()
        val prec = if (cur.inProva && cur.precedente in contesti.indices) cur.precedente else cur.id
        if (cur.inProva) cur.inProva = false
        nuovo.inProva = true
        nuovo.precedente = prec
        attivo = nuovo.id
    }

    private fun chiudiPeriodo(tMs: Long, prossimo: TipoPeriodo, motivo: String) {
        blocco?.let { valutaBlocco(it, finePeriodo = true) }
        blocco = null
        val r = periodi.chiudiEApri(tMs, prossimo, attivo, motivo)

        for ((k, riass) in r.serie) {
            if (k.contesto == CTX_MOTO) { nMoto[k.famiglia]?.replica?.aggiungiPeriodo(riass); continue }
            val ctx = contesti.getOrNull(k.contesto) ?: continue
            val fa = ctx.fam[k.famiglia] ?: continue
            (if (k.veicolo) fa.v else fa.n).replica.aggiungiPeriodo(riass)
        }

        val sm = VerificaGps.smentita(r.parlato, r.contraddizioni)
        if (sm != null) esiti.aggiungi(sm)

        val cur = corrente()
        if (cur.inProva && sm != null && r.contestoAllApertura == cur.id) {
            if (sm) {
                val p = cur.precedente
                cur.inProva = false
                if (p in contesti.indices) attivo = p
                eventi.add("CONTESTO SMENTITO: ${cur.id} → torno a $p")
            } else {
                cur.inProva = false
                eventi.add("CONTESTO CONFERMATO: ${cur.id}")
            }
        }
        eventi.add(rigaPeriodo(r, sm))
        salvare = true
        sporco = true
    }

    private fun rigaPeriodo(r: RiepilogoPeriodo, sm: Boolean?): String {
        val ctx = contesti.getOrNull(r.contestoAllApertura)
        val sb = StringBuilder("PERIODO CHIUSO id=${r.id} tipo=${r.tipo} durata=${(r.tFineMs - r.tInizioMs) / 1000}s " +
            "motivo=${r.motivoChiusura} ctx=${r.contestoAllApertura} verifica=${when (sm) { null -> "nessuna"; true -> "SMENTITA"; false -> "ok" }} " +
            "(${r.contraddizioni}/${r.parlato})")
        if (ctx != null) for ((f, fa) in ctx.fam) {
            val rv = r.serie[ChiaveSerie(ctx.id, f, true)]; val rn = r.serie[ChiaveSerie(ctx.id, f, false)]
            sb.append(" | $f essV=${fmt(rv?.ess)} essN=${fmt(rn?.ess)} nInfo=${fmt(fa.v.replica.nInfoStimata)}/${fmt(fa.n.replica.nInfoStimata)}")
            sb.append(" k=${fa.v.replica.k}/${fa.n.replica.k} tauV=${fmt(fa.v.replica.tau2()?.let { sqrt(it) })}")
            sb.append(" d=${fmt(fa.dPrimo())} dPred=${fmt(fa.dPrimoPredittivo())}")
            famigliaControMoto(ctx, f)?.let { fm ->
                sb.append(" moto: nInfo=${fmt(fm.n.replica.nInfoStimata)} k=${fm.n.replica.k} dPred=${fmt(fm.dPrimoPredittivo())}")
            }
        }
        return sb.toString()
    }

    private fun fmt(x: Double?): String =
        if (x == null || !x.isFinite()) "n/d" else String.format(java.util.Locale.US, "%.3f", x)

    fun diagnosi(): Diagnosi {
        val fam = corrente().fam.values
        val numerose = fam.count { it.numerosa() }
        val separateClassiche = fam.count { it.numerosa() && it.separataClassica() }
        val validate = fam.count { it.validata() }
        val numerosita = numerose >= Leggi.K_FAMIGLIE
        val separazione = separateClassiche >= Leggi.K_FAMIGLIE
        val replicazione = validate >= Leggi.K_FAMIGLIE
        val copertura = finestreTotali > 0 &&
            finestreInDominio.toDouble() / finestreTotali >= 1.0 - Leggi.FRAZIONE
        val eccessive = esiti.eccessive()
        val livello = when {
            eccessive -> Maturita.IMMATURO
            replicazione && copertura -> Maturita.MATURO
            separazione -> Maturita.PARZIALE
            else -> Maturita.IMMATURO
        }
        return Diagnosi(numerosita, separazione, copertura, replicazione, eccessive,
            livello, contesti.size, attivo)
    }

    fun diagnosticaFamiglia(f: Famiglia): DiagnosticaFamiglia? =
        corrente().fam[f]?.let { diag(it) }

    fun diagnosticaALong(): DiagnosticaFamiglia = diag(candidataALong)

    private fun diag(fa: FamigliaAppresa) = DiagnosticaFamiglia(
        fa.v.nPasso, fa.n.nPasso, fa.dPrimo(),
        fa.v.replica.nInfoStimata, fa.n.replica.nInfoStimata,
        fa.dPrimoPredittivo(), fa.v.replica.k, fa.n.replica.k)

    fun contestoNumeroSicuro(i: Int): Contesto? = contesti.getOrNull(i)
    fun famiglieValidateAttivo(): Int = corrente().fam.values.count { it.validata() }

    fun esporta(): StatoApprendimento = StatoApprendimento(
        finestreTotali, finestreInDominio, attivo, esiti.elenco(),
        contesti.map { it.copia() }, candidataALong.copia(),

        nMoto.entries.filter { it.value.nPasso > 1.0 || it.value.replica.k > 0 || it.value.replica.nInfoStimata > 0.0 }
            .associateTo(LinkedHashMap()) { it.key to it.value.copia() })

    fun ripristina(s: StatoApprendimento) {
        contesti.clear()
        for ((i, c) in s.contesti.withIndex()) contesti.add(Contesto(i, c.copia().fam, c.origine, c.inProva, c.precedente))
        if (contesti.isEmpty()) contesti.add(Contesto.daSemi(0, semiIniziali, OrigineContesto.INIZIALE))
        finestreTotali = s.finestreTotali; finestreInDominio = s.finestreInDominio
        attivo = if (s.attivo in contesti.indices) s.attivo else 0
        for (ctx in contesti) if (ctx.precedente !in contesti.indices) { ctx.precedente = -1; ctx.inProva = false }
        esiti = EsitiRecenti(s.esiti)
        candidataALong.v.mu = s.candidata.v.mu; candidataALong.v.sigma = s.candidata.v.sigma; candidataALong.v.nPasso = s.candidata.v.nPasso
        candidataALong.n.mu = s.candidata.n.mu; candidataALong.n.sigma = s.candidata.n.sigma; candidataALong.n.nPasso = s.candidata.n.nPasso
        nMoto.clear()
        for (f in Famiglia.values()) (s.nMoto[f]?.copia() ?: nMotoDaSemi(f))?.let { nMoto[f] = it }
        coda.clear(); blocco = null; tPrecMs = null; dtObliato = 0.0
        periodi = GestorePeriodi()
        sporco = false
    }

    fun vuoto(): Boolean = contesti.all { it.vuoto() }
}

class StatoApprendimento(
    val finestreTotali: Int,
    val finestreInDominio: Int,
    val attivo: Int,
    val esiti: List<Boolean>,
    val contesti: List<Contesto>,
    val candidata: FamigliaAppresa,

    val nMoto: Map<Famiglia, Stima> = emptyMap()
)
