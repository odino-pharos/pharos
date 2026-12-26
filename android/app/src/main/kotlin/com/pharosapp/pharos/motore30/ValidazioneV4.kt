package com.pharosapp.pharos.motore30

import java.io.File
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max

class ValidazioneV4 {
    data class Chiave(val ctx: Int, val f: Famiglia, val veicolo: Boolean)

    class Aperta {
        var valori = SerieCrescente()
        val pezzi = ArrayList<RiassuntoSerie>()
        var continuitaNonDimostrata = 0

        fun spezza() {
            val r = RiassuntoSerie.da(valori.valori()) ?: return
            pezzi.add(r)
            valori = SerieCrescente()
        }

        fun riga(): RigaUnita? {
            val tutti = ArrayList<RiassuntoSerie>(pezzi)
            RiassuntoSerie.da(valori.valori())?.let { tutti.add(it) }
            var n = 0.0; var s = 0.0; var e = 0.0
            for (p in tutti) { n += p.n; s += p.n * p.media; e += p.ess }
            if (n < 2.0) return null
            val m = s / n
            var m2 = 0.0
            for (p in tutti) m2 += (p.n - 1) * p.varianza + p.n * (p.media - m) * (p.media - m)
            val pav = Leggi.RISOLUZIONE_MINIMA * Leggi.RISOLUZIONE_MINIMA
            val s2 = max(m2 / (n - 1.0), pav)
            return RigaUnita(n, m, s2, e.coerceIn(1.0, n))
        }
    }

    private val righe = LinkedHashMap<Chiave, ArrayList<RigaUnita>>()
    private val aperte = LinkedHashMap<Chiave, Aperta>()
    private val nonDimostrate = HashMap<Chiave, Int>()
    private val stati = HashMap<Pair<Int, Famiglia>, CriterioV4.Stato>()
    private val ultimi = HashMap<Pair<Int, Famiglia>, CriterioV4.Esito>()
    private val daValutare = LinkedHashSet<Int>()

    private val passaggioSegnalato = HashSet<Int>()

    fun registra(ctx: Int, f: Famiglia, veicolo: Boolean, x: Double) {
        if (ctx < 0 || !x.isFinite()) return
        chiudiClasse(!veicolo)
        aperte.getOrPut(Chiave(ctx, f, veicolo)) { Aperta() }.valori.aggiungi(x)
    }

    private fun chiudiClasse(veicolo: Boolean) {
        if (aperte.isEmpty()) return
        val it = aperte.entries.iterator()
        while (it.hasNext()) {
            val (k, a) = it.next()
            if (k.veicolo != veicolo) continue
            val r = a.riga()
            if (r != null) {
                righe.getOrPut(k) { ArrayList() }.add(r)
                if (a.continuitaNonDimostrata > 0) nonDimostrate[k] = (nonDimostrate[k] ?: 0) + 1
                daValutare.add(k.ctx)
            }
            it.remove()
        }
    }

    fun spezzaAperte() { for (a in aperte.values) a.spezza() }

    fun segnaRiavvio() { for (a in aperte.values) a.continuitaNonDimostrata++ }

    fun fondi(da: Int, a: Int) {
        if (da == a) return
        for (k in righe.keys.filter { it.ctx == da }.toList()) {
            val dest = righe.getOrPut(Chiave(a, k.f, k.veicolo)) { ArrayList() }
            dest.addAll(righe.remove(k)!!)
        }
        for (k in nonDimostrate.keys.filter { it.ctx == da }.toList()) {
            val ka = Chiave(a, k.f, k.veicolo)
            nonDimostrate[ka] = (nonDimostrate[ka] ?: 0) + (nonDimostrate.remove(k) ?: 0)
        }
        for (k in aperte.keys.filter { it.ctx == da }.toList()) {
            val sorgente = aperte.remove(k)!!
            sorgente.spezza()
            val dest = aperte.getOrPut(Chiave(a, k.f, k.veicolo)) { Aperta() }
            dest.spezza()
            dest.pezzi.addAll(sorgente.pezzi)
            dest.valori.let { v -> for (x in sorgente.valori.valori()) v.aggiungi(x) }
            dest.continuitaNonDimostrata += sorgente.continuitaNonDimostrata
        }
        for (f in Famiglia.values()) { stati.remove(da to f); ultimi.remove(da to f) }
        passaggioSegnalato.remove(da)
        daValutare.remove(da)
        daValutare.add(a)
    }

    class Vecchio(val validata: Boolean, val dPred: Double?)

    fun valutaInSospeso(vecchio: (Int, Famiglia) -> Vecchio?): List<String> {
        if (daValutare.isEmpty()) return emptyList()
        val out = ArrayList<String>()
        val ctxs = daValutare.toList()
        daValutare.clear()
        for (ctx in ctxs) {
            var passaggioR = false; var passaggioA = false
            for (f in Famiglia.values()) {
                val rv = righe[Chiave(ctx, f, true)] ?: emptyList<RigaUnita>()
                val rn = righe[Chiave(ctx, f, false)] ?: emptyList<RigaUnita>()
                if (rv.isEmpty() && rn.isEmpty()) continue
                val prima = stati[ctx to f] ?: CriterioV4.Stato.INIZIALE
                val es = try { CriterioV4.valuta(rv, rn, prima) } catch (t: Throwable) {
                    out.add("CRITERIO NUOVO ctx=$ctx ${f.name}: calcolo non riuscito (${t.javaClass.simpleName}) — stato invariato")
                    continue
                }
                stati[ctx to f] = es.stato
                ultimi[ctx to f] = es
                val vk = vecchio(ctx, f)
                val conflitto = es.stato == CriterioV4.Stato.NON_SEPARA && vk?.validata == true
                val passa = es.nelDominio && es.numerose && es.dBasso >= Leggi.D_PRIMO_ZERO
                if (f == Famiglia.R) passaggioR = passa
                if (f == Famiglia.A) passaggioA = passa
                out.add(riga(ctx, f, es, prima, vk, conflitto))
            }
            if (passaggioR && passaggioA && ctx !in passaggioSegnalato) {
                passaggioSegnalato.add(ctx)
                out.add("CRITERIO NUOVO ctx=$ctx: condizioni del PASSAGGIO alla Fase B soddisfatte (R e A numerose, " +
                    "limite basso ≥ ${Leggi.D_PRIMO_ZERO}) — passaggio NON attivato: in questa versione governa il vecchio criterio")
            }
        }
        return out
    }

    private fun f2(x: Double?): String =
        if (x == null || !x.isFinite()) "n/d" else String.format(Locale.US, "%.2f", x)

    private fun riga(ctx: Int, f: Famiglia, es: CriterioV4.Esito, prima: CriterioV4.Stato, vk: Vecchio?, conflitto: Boolean): String {
        val v = es.v; val n = es.n
        val margVecchio = vk?.dPred?.let { it / Leggi.D_PRIMO_ZERO }
        val margNuovo = if (es.dBasso.isFinite()) es.dBasso / Leggi.D_PRIMO_ZERO else null
        val cambia = if (es.stato != prima) " · CAMBIA STATO ${prima.name}→${es.stato.name}" else ""
        return "CRITERIO NUOVO ctx=$ctx ${f.name}: " +
            "vecchio=${if (vk?.validata == true) "validata" else "non validata"} dPred=${f2(vk?.dPred)} | " +
            "nuovo d′=[${f2(es.dBasso)}; ${f2(es.dAlto)}] numerose=${if (es.numerose) "si" else "no"} " +
            "dominio=${if (es.nelDominio) "si" else "no"} " +
            "unita=${v?.k ?: 0}/${n?.k ?: 0} nonDimostrate=${nonDimostrate[Chiave(ctx, f, true)] ?: 0}/${nonDimostrate[Chiave(ctx, f, false)] ?: 0} " +
            "dip=${f2(v?.fattoreDip)}/${f2(n?.fattoreDip)} keq/k=${f2(v?.keqSuK)}/${f2(n?.keqSuK)} " +
            "rs=${f2(v?.spearman)}/${f2(n?.spearman)} " +
            "tau2=[${fmtE(v?.tau2Basso)};${fmtE(v?.tau2Alto)}]/[${fmtE(n?.tau2Basso)};${fmtE(n?.tau2Alto)}] " +
            "→ stato=${es.stato.name}${if (es.nonSo) " (non so)" else ""}$cambia · " +
            "PROTEZIONE usa il VECCHIO (${if (vk?.validata == true) "validata" else "non validata"}) · " +
            "margine vecchio=${f2(margVecchio)}x nuovo(basso)=${f2(margNuovo)}x" +
            (if (conflitto) " · CONFLITTO: il nuovo dice che non separa, il vecchio la valida" else "")
    }

    private fun fmtE(x: Double?): String = if (x == null || !x.isFinite()) "n/d" else String.format(Locale.US, "%.3g", x)

    fun perFamiglia(ctx: Int, f: Famiglia): Map<String, Any?> {
        val es = ultimi[ctx to f]
        return mapOf(
            "nuovoStato" to (stati[ctx to f] ?: CriterioV4.Stato.INIZIALE).name,
            "nuovoNonSo" to (es?.nonSo ?: true),
            "nuovoDBasso" to es?.dBasso?.takeIf { it.isFinite() },
            "nuovoDAlto" to es?.dAlto?.takeIf { it.isFinite() },
            "nuovoNumerose" to (es?.numerose ?: false),
            "nuovoDominio" to (es?.nelDominio ?: false),
            "nuovoUnitaV" to (righe[Chiave(ctx, f, true)]?.size ?: 0),
            "nuovoUnitaN" to (righe[Chiave(ctx, f, false)]?.size ?: 0)
        )
    }

    fun unitaTotali(): Int = righe.values.sumOf { it.size }

    companion object {
        const val NOME = "validazione.txt"
        const val NOME_TMP = "validazione.tmp"
        @Volatile var ultimoEsito: String = "mai"
    }

    fun testo(): String {
        spezzaAperte()
        val sb = StringBuilder("validazione 1\n")
        fun cl(v: Boolean) = if (v) "V" else "N"
        for ((k, lista) in righe) for (r in lista)
            sb.append("r ${k.ctx} ${k.f.name} ${cl(k.veicolo)} ${r.n} ${r.m} ${r.s2} ${r.e}\n")
        for ((k, a) in aperte) {
            for (p in a.pezzi) sb.append("p ${k.ctx} ${k.f.name} ${cl(k.veicolo)} ${p.n} ${p.media} ${p.varianza} ${p.ess}\n")
            if (a.continuitaNonDimostrata > 0) sb.append("c ${k.ctx} ${k.f.name} ${cl(k.veicolo)} ${a.continuitaNonDimostrata}\n")

            for (x in a.valori.valori()) sb.append("x ${k.ctx} ${k.f.name} ${cl(k.veicolo)} $x\n")
        }
        for ((k, n) in nonDimostrate) sb.append("d ${k.ctx} ${k.f.name} ${cl(k.veicolo)} $n\n")
        for ((k, s) in stati) sb.append("s ${k.first} ${k.second.name} ${s.name}\n")
        for (c in passaggioSegnalato) sb.append("b $c\n")
        sb.append("fine\n")
        return sb.toString()
    }

    fun salva(dir: File): Boolean = try {
        val tmp = File(dir, NOME_TMP)
        java.io.FileOutputStream(tmp).use { o -> o.write(testo().toByteArray(Charsets.UTF_8)); o.fd.sync() }
        val ok = tmp.renameTo(File(dir, NOME))
        ultimoEsito = if (ok) "salvato (${unitaTotali()} unita')" else "promozione fallita"
        ok
    } catch (t: Throwable) {
        ultimoEsito = "salvataggio fallito (${t.javaClass.simpleName})"; false
    }

    fun carica(dir: File, oraMs: Long = System.currentTimeMillis()): String {
        val f = File(dir, NOME)
        if (!f.exists()) { ultimoEsito = "nessun file: si parte da zero"; return ultimoEsito }
        return try {
            val linee = f.readLines(Charsets.UTF_8)
            require(linee.firstOrNull() == "validazione 1" && linee.lastOrNull { it.isNotBlank() } == "fine") { "intestazione o fine mancante" }
            val r2 = LinkedHashMap<Chiave, ArrayList<RigaUnita>>()
            val a2 = LinkedHashMap<Chiave, Aperta>()
            val d2 = HashMap<Chiave, Int>()
            val s2 = HashMap<Pair<Int, Famiglia>, CriterioV4.Stato>()
            val b2 = HashSet<Int>()
            for (l in linee.drop(1)) {
                val w = l.trim().split(' ')
                if (w.isEmpty() || w[0].isEmpty() || w[0] == "fine") continue
                fun ch() = Chiave(w[1].toInt(), Famiglia.valueOf(w[2]), w[3] == "V")
                when (w[0]) {
                    "r" -> r2.getOrPut(ch()) { ArrayList() }.add(RigaUnita(w[4].toDouble(), w[5].toDouble(), w[6].toDouble(), w[7].toDouble()))
                    "p" -> a2.getOrPut(ch()) { Aperta() }.pezzi.add(RiassuntoSerie(w[4].toDouble().toInt(), w[5].toDouble(), w[6].toDouble(), w[7].toDouble()))
                    "c" -> a2.getOrPut(ch()) { Aperta() }.continuitaNonDimostrata = w[4].toInt()
                    "x" -> a2.getOrPut(ch()) { Aperta() }.valori.aggiungi(w[4].toDouble())
                    "d" -> d2[ch()] = w[4].toInt()
                    "s" -> s2[w[1].toInt() to Famiglia.valueOf(w[2])] = CriterioV4.Stato.valueOf(w[3])
                    "b" -> b2.add(w[1].toInt())
                    else -> throw IllegalArgumentException("riga sconosciuta: ${w[0]}")
                }
            }
            righe.clear(); righe.putAll(r2)
            aperte.clear(); aperte.putAll(a2)
            nonDimostrate.clear(); nonDimostrate.putAll(d2)
            stati.clear(); stati.putAll(s2)
            passaggioSegnalato.clear(); passaggioSegnalato.addAll(b2)
            ultimi.clear()
            segnaRiavvio()
            ultimoEsito = "caricato (${unitaTotali()} unita', ${aperte.size} aperte riprese con continuita' non dimostrata)"
            ultimoEsito
        } catch (t: Throwable) {
            try { f.renameTo(File(dir, "$NOME.corrotto-$oraMs")) } catch (_: Throwable) { }
            righe.clear(); aperte.clear(); nonDimostrate.clear(); stati.clear(); ultimi.clear(); passaggioSegnalato.clear()
            ultimoEsito = "ILLEGGIBILE (${t.javaClass.simpleName}: ${t.message}) — messo da parte, si riparte da zero"
            ultimoEsito
        }
    }
}
