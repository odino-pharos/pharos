package com.pharosapp.pharos.motore30

import java.io.File
import kotlin.math.max

object ModelloPersistente {

    const val SCHEMA = 2

    const val CONTRATTO = "3.4.0"
    private const val CONTRATTO_321 = "3.2.1"
    private val GRANDEZZE_CAMBIATE_34 = setOf(Famiglia.T, Famiglia.V)

    private const val CONTRATTO_30 = "3.0.0"
    private const val CONTRATTO_32 = "3.2.0"
    private val GRANDEZZE_CAMBIATE_32 = setOf(Famiglia.LAT, Famiglia.T, Famiglia.V)
    private const val SCHEMA_1 = 1
    private const val CONTRATTO_1 = "3.0.0-rev5"
    const val NOME = "modello.txt"
    const val NOME_TMP = "modello.tmp"
    const val NOME_PREC = "modello.prec"
    const val NOME_V1 = "modello.v1.bak"
    private const val INTESTAZIONE = "PHAROS-MODELLO"
    private val LOCK = Any()

    @Volatile var ultimoEsito: String = "mai letto"
        private set
    @Volatile var salvataggi: Long = 0L
        private set

    @Volatile var ultimaFonte: String = "-"
        private set

    @Volatile var ultimoMigrato: Boolean = false
        private set

    fun crc(corpo: String): Long {
        var h = 1469598103934665603L
        for (c in corpo) { h = h xor c.code.toLong(); h *= 1099511628211L }
        return h and 0x7FFFFFFFFFFFFFFFL
    }

    private fun n(x: Double): String = if (!x.isFinite()) "nan" else java.lang.Double.toString(x)
    private fun d(s: String): Double = if (s == "nan") Double.NaN else s.toDouble()

    fun componi(s: StatoApprendimento): String {
        val sb = StringBuilder()
        sb.append("cont ${s.finestreTotali} ${s.finestreInDominio} ${s.attivo} ${s.contesti.size}\n")
        sb.append("esiti ${if (s.esiti.isEmpty()) "-" else s.esiti.joinToString("") { if (it) "1" else "0" }}\n")
        for ((i, ctx) in s.contesti.withIndex()) {
            sb.append("ctx $i ${ctx.origine} ${if (ctx.inProva) 1 else 0} ${ctx.precedente}\n")
            for ((f, fa) in ctx.fam) {
                rigaStima(sb, i, f, "V", fa.v)
                rigaStima(sb, i, f, "N", fa.n)
            }
        }
        sb.append("cand V ${n(s.candidata.v.mu)} ${n(s.candidata.v.sigma)} ${n(s.candidata.v.nPasso)}\n")
        sb.append("cand N ${n(s.candidata.n.mu)} ${n(s.candidata.n.sigma)} ${n(s.candidata.n.nPasso)}\n")
        for ((f, st) in s.nMoto) {
            val r = st.replica
            sb.append("m $f ${n(st.mu)} ${n(st.sigma)} ${n(st.nPasso)} ${n(r.nInfoStimata)} ")
            sb.append("${n(r.sw)} ${n(r.sw2)} ${n(r.swx)} ${n(r.swx2)} ${r.k} ${n(r.sv)} ${n(r.snu)}\n")
        }
        return sb.toString()
    }

    private fun rigaStima(sb: StringBuilder, i: Int, f: Famiglia, cl: String, st: Stima) {
        val r = st.replica
        sb.append("s $i $f $cl ${n(st.mu)} ${n(st.sigma)} ${n(st.nPasso)} ${n(r.nInfoStimata)} ")
        sb.append("${n(r.sw)} ${n(r.sw2)} ${n(r.swx)} ${n(r.swx2)} ${r.k} ${n(r.sv)} ${n(r.snu)}\n")
    }

    fun testoCompleto(s: StatoApprendimento): String {
        val corpo = componi(s)
        return "$INTESTAZIONE $SCHEMA $CONTRATTO\ncrc ${crc(corpo)}\n$corpo"
    }

    internal fun scriviTmp(dir: File, testo: String) {
        if (!dir.exists()) dir.mkdirs()
        java.io.FileOutputStream(File(dir, NOME_TMP)).use { fo ->
            fo.write(testo.toByteArray(Charsets.UTF_8))
            fo.flush()
            fo.fd.sync()
        }
    }

    internal fun ruotaPrec(dir: File): Boolean {
        val txt = File(dir, NOME)
        return if (txt.exists()) txt.renameTo(File(dir, NOME_PREC)) else true
    }

    internal fun promuoviTmp(dir: File): Boolean = File(dir, NOME_TMP).renameTo(File(dir, NOME))

    fun salva(dir: File, ap: Apprendimento): Boolean {
        synchronized(LOCK) {
            return try {
                if (ap.vuoto() && (File(dir, NOME).exists() || File(dir, NOME_PREC).exists())) {
                    ultimoEsito = "rifiutato: stato vuoto su un modello esistente"
                    return false
                }
                scriviTmp(dir, testoCompleto(ap.esporta()))
                if (!ruotaPrec(dir)) { ultimoEsito = "rotazione fallita"; return false }
                if (!promuoviTmp(dir)) { ultimoEsito = "promozione fallita"; return false }
                salvataggi++
                ultimoEsito = "salvato"
                true
            } catch (t: Throwable) {
                ultimoEsito = "salvataggio fallito (${t.javaClass.simpleName})"
                false
            }
        }
    }

    class Lettura(val stato: StatoApprendimento?, val schema: Int, val motivo: String)

    fun interpreta(testo: String, semi: Map<Famiglia, DoubleArray>): Lettura {
        return try {
            val righe = testo.split("\n")
            if (righe.size < 3) return Lettura(null, 0, "file troncato")
            val cap = righe[0].split(" ")
            if (cap.size != 3 || cap[0] != INTESTAZIONE) return Lettura(null, 0, "intestazione non riconosciuta")
            val schema = cap[1].toIntOrNull() ?: return Lettura(null, 0, "schema illeggibile")
            val corpoRighe = righe.drop(2)
            val corpo = corpoRighe.joinToString("\n")
            val atteso = righe[1].split(" ").getOrNull(1)?.toLongOrNull()

            val crcOk = atteso != null && (atteso == crc(corpo) || atteso == crc(corpo + "\n") ||
                atteso == crc(corpo.trimEnd('\n') + "\n"))
            if (!crcOk) return Lettura(null, schema, "somma di controllo non torna")
            when {
                schema == SCHEMA && cap[2] == CONTRATTO -> Lettura(leggi2(corpo, semi), 2, "caricato")
                schema == SCHEMA && cap[2] == CONTRATTO_321 ->
                    Lettura(leggi2(corpo, semi, GRANDEZZE_CAMBIATE_34), 2,
                        "caricato dal contratto 3.2.1 (R, A e LAT conservate; T e V ripartono: rotazione lenta e stabilita' della vibrazione)")
                schema == SCHEMA && cap[2] == CONTRATTO_32 ->
                    Lettura(leggi2(corpo, semi, GRANDEZZE_CAMBIATE_32), 2,
                        "caricato dal contratto 3.2.0 (R e A conservate, LAT/T/V ripartono in scala logaritmica)")
                schema == SCHEMA && cap[2] == CONTRATTO_30 ->
                    Lettura(leggi2(corpo, semi, GRANDEZZE_CAMBIATE_32), 2,
                        "caricato dal contratto 3.0.0 (R e A conservate, LAT/T/V ripartono: misurano grandezze nuove)")
                schema == SCHEMA_1 && cap[2] == CONTRATTO_1 -> Lettura(migra1(corpo, semi), 1, "migrato dallo schema 1")
                else -> Lettura(null, schema, "schema/contratto sconosciuti (${cap[1]} ${cap[2]})")
            }
        } catch (t: Throwable) {
            Lettura(null, 0, "illeggibile (${t.javaClass.simpleName})")
        }
    }

    private fun leggi2(corpo: String, semi: Map<Famiglia, DoubleArray>,
                       daScartare: Set<Famiglia> = emptySet()): StatoApprendimento {
        val righe = corpo.trim().split("\n")
        val testa = righe[0].split(" ")
        require(testa.size == 5 && testa[0] == "cont")
        val tot = testa[1].toInt(); val dom = testa[2].toInt(); val att = testa[3].toInt(); val quanti = testa[4].toInt()
        require(quanti in 1..10_000)
        val es = righe[1].split(" ")
        require(es.size == 2 && es[0] == "esiti")
        val esiti = if (es[1] == "-") emptyList() else es[1].map { require(it == '0' || it == '1'); it == '1' }
        val contesti = ArrayList<Contesto>()
        for (i in 0 until quanti) contesti.add(Contesto.daSemi(i, semi, OrigineContesto.INIZIALE))
        var candV: Stima? = null; var candN: Stima? = null
        val nMoto = LinkedHashMap<Famiglia, Stima>()
        for (r in righe.drop(2)) {
            val t = r.split(" ")
            when (t[0]) {
                "ctx" -> {
                    require(t.size == 5)
                    val i = t[1].toInt(); require(i in 0 until quanti)
                    val c = contesti[i]
                    c.origine = OrigineContesto.valueOf(t[2]); c.inProva = t[3] == "1"; c.precedente = t[4].toInt()
                }
                "s" -> {
                    require(t.size == 15)
                    val i = t[1].toInt(); require(i in 0 until quanti)
                    val fam = Famiglia.valueOf(t[2])
                    if (fam in daScartare) continue
                    val st = Stima(d(t[4]), d(t[5]), d(t[6]),
                        Replica(d(t[7]), d(t[8]), d(t[9]), d(t[10]), d(t[11]), t[12].toInt(), d(t[13]), d(t[14])))
                    val fa = contesti[i].fam[fam] ?: continue
                    contesti[i].fam[fam] = if (t[3] == "V") FamigliaAppresa(st, fa.n) else FamigliaAppresa(fa.v, st)
                }
                "cand" -> {
                    require(t.size == 5)
                    val st = Stima(d(t[2]), d(t[3]), d(t[4]))
                    if (t[1] == "V") candV = st else candN = st
                }
                "m" -> {
                    require(t.size == 13)
                    val fam = Famiglia.valueOf(t[1])
                    if (fam in daScartare) continue
                    nMoto[fam] = Stima(d(t[2]), d(t[3]), d(t[4]),
                        Replica(d(t[5]), d(t[6]), d(t[7]), d(t[8]), d(t[9]), t[10].toInt(), d(t[11]), d(t[12])))
                }
            }
        }
        val cand = FamigliaAppresa(candV ?: Stima(0.0, 1.0, 1.0), candN ?: Stima(0.0, 1.0, 1.0))
        return StatoApprendimento(tot, dom, att, esiti, contesti, cand, nMoto)
    }

    fun migra1(corpo: String, semi: Map<Famiglia, DoubleArray>): StatoApprendimento {
        val righe = corpo.trim().split("\n")
        val testa = righe[0].split(" ")
        require(testa.size == 7 && testa[0] == "cont")
        val tot = testa[1].toInt(); val dom = testa[2].toInt(); val quanti = testa[6].toInt()
        require(quanti in 1..10_000)
        val contesti = ArrayList<Contesto>()
        for (i in 0 until quanti) contesti.add(Contesto.daSemi(i, semi, OrigineContesto.MIGRATO))
        var candV: Stima? = null; var candN: Stima? = null
        val pav2 = Leggi.RISOLUZIONE_MINIMA * Leggi.RISOLUZIONE_MINIMA
        for (r in righe.drop(1)) {
            val t = r.split(" ")
            if (t[0] == "d" && t.size == 11) {
                val i = t[1].toInt(); if (i !in 0 until quanti) continue
                val fam = Famiglia.valueOf(t[2])
                if (fam in GRANDEZZE_CAMBIATE_32) continue
                val mu = d(t[4]); val sg = d(t[5]); val ne = d(t[6])
                val rep = if (ne >= 2.0 && mu.isFinite() && sg.isFinite()) {
                    val s2 = max(sg * sg, pav2); val w = ne / s2
                    Replica(ne, w, w * w, w * mu, w * mu * mu, 1, (ne - 1.0) * s2, ne - 1.0)
                } else Replica()
                val st = Stima(mu, sg, ne, rep)
                val fa = contesti[i].fam[fam] ?: continue
                contesti[i].fam[fam] = if (t[3] == "V") FamigliaAppresa(st, fa.n) else FamigliaAppresa(fa.v, st)
            } else if (t[0] == "cand" && t.size == 9) {
                val st = Stima(d(t[2]), d(t[3]), d(t[4]))
                if (t[1] == "V") candV = st else candN = st
            }
        }
        var att = 0; var best = -1.0
        for ((i, c) in contesti.withIndex()) {
            val m = c.fam.values.maxOfOrNull { it.v.nPasso } ?: 0.0
            if (m > best) { best = m; att = i }
        }
        val cand = FamigliaAppresa(candV ?: Stima(0.0, 1.0, 1.0), candN ?: Stima(0.0, 1.0, 1.0))
        return StatoApprendimento(tot, dom, att, emptyList(), contesti, cand)
    }

    fun carica(dir: File, ap: Apprendimento, semi: Map<Famiglia, DoubleArray>, oraMs: Long = System.currentTimeMillis()): Boolean {
        synchronized(LOCK) {
            ultimoMigrato = false; ultimaFonte = "-"
            val candidati = listOf(NOME, NOME_TMP, NOME_PREC).map { File(dir, it) }
            val esistenti = candidati.filter { it.exists() }
            if (esistenti.isEmpty()) { ultimoEsito = "nessun modello"; return false }
            val motivi = ArrayList<String>()
            for (f in esistenti) {
                val testo = try { f.readText(Charsets.UTF_8) } catch (t: Throwable) { motivi.add("${f.name}: non leggibile"); continue }
                val l = interpreta(testo, semi)
                if (l.stato == null) { motivi.add("${f.name}: ${l.motivo}"); continue }
                if (l.schema == SCHEMA_1) {
                    val bak = File(dir, NOME_V1)
                    if (!bak.exists()) try { f.copyTo(bak) } catch (t: Throwable) { motivi.add("copia v1 fallita") }
                    ultimoMigrato = true
                }

                val intest = testo.lineSequence().firstOrNull() ?: ""
                if (l.schema == SCHEMA && intest.startsWith("$INTESTAZIONE $SCHEMA ") && intest != "$INTESTAZIONE $SCHEMA $CONTRATTO") {
                    val vecchio = intest.substringAfterLast(' ').filter { it.isLetterOrDigit() || it == '.' }
                    val bak = File(dir, "modello.contratto-$vecchio.bak")
                    if (!bak.exists()) try { f.copyTo(bak) } catch (_: Throwable) { motivi.add("copia del contratto $vecchio fallita") }
                }
                ap.ripristina(l.stato)
                ultimaFonte = f.name
                ultimoEsito = l.motivo + " da ${f.name}" + if (motivi.isEmpty()) "" else " (scartati: ${motivi.joinToString("; ")})"
                return true
            }
            for (f in esistenti) try { f.renameTo(File(dir, "${f.name}.corrotto-$oraMs")) } catch (_: Throwable) { }
            ultimoEsito = "ILLEGGIBILE: ${motivi.joinToString("; ")} — file conservati con suffisso .corrotto-$oraMs"
            return false
        }
    }

    fun ultimoSalvataggioMs(dir: File): Long? {
        val f = File(dir, NOME)
        return if (f.exists()) f.lastModified() else null
    }

    fun stato(): String = "modello: $ultimoEsito, $salvataggi salvataggi"
}
