package com.pharosapp.pharos

import android.content.Context
import android.content.SharedPreferences
import com.pharosapp.pharos.logic.RilevatoreCammino
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sqrt

object PharosCammino {

    private const val PREFS = "pharos_cammino"

    const val MIN_ESEMPI = 10

    const val FINESTRA_PARTENZA_MS = 180_000L

    const val V_AUTO_CERTA_MS = 7.0

    const val MIN_FINESTRE_AUTO = 450L

    private class Campione(val wallMs: Long, val lnAmp: Double, val fPasso: Double, val inTragitto: Boolean)
    private val attesa = ArrayList<Campione>()

    private fun prefs(ctx: Context): SharedPreferences = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private fun oggi(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())

    private class Welford(val n: Long, val m: Double, val s: Double)
    private fun aggiungiStat(p: SharedPreferences, e: SharedPreferences.Editor, chiave: String, x: Double,
                             pend: HashMap<String, Welford> = HashMap()) {
        val prima = pend[chiave] ?: Welford(p.getLong("${chiave}_n", 0L),
            java.lang.Double.longBitsToDouble(p.getLong("${chiave}_m", 0L)),
            java.lang.Double.longBitsToDouble(p.getLong("${chiave}_s", 0L)))
        val n = prima.n + 1
        val d = x - prima.m
        val m2 = prima.m + d / n
        val s2 = prima.s + d * (x - m2)
        pend[chiave] = Welford(n, m2, s2)
        e.putLong("${chiave}_n", n).putLong("${chiave}_m", java.lang.Double.doubleToRawLongBits(m2))
         .putLong("${chiave}_s", java.lang.Double.doubleToRawLongBits(s2))
    }
    private class Stat(val n: Long, val media: Double, val sd: Double)
    private fun stat(p: SharedPreferences, chiave: String): Stat {
        val n = p.getLong("${chiave}_n", 0L)
        val m = java.lang.Double.longBitsToDouble(p.getLong("${chiave}_m", 0L))
        val s = java.lang.Double.longBitsToDouble(p.getLong("${chiave}_s", 0L))
        return Stat(n, m, if (n > 1) sqrt(s / (n - 1)) else Double.NaN)
    }

    private fun pulizia341(p: SharedPreferences, e: SharedPreferences.Editor) {
        if (p.getBoolean("pulito_341", false)) return
        val n = p.getLong("auto_amp_n", 0L)
        for (k in listOf("auto_amp", "auto_f")) for (x in listOf("_n", "_m", "_s")) e.remove(k + x)
        e.putBoolean("pulito_341", true)
        PharosLog.write(PharosLog.T_SPEED, "CAMMINO: voce dell'auto azzerata una volta (3.4.1) — $n esempi della 3.4.0 non affidabili")
    }

    private fun pulizia370(p: SharedPreferences, e: SharedPreferences.Editor) {
        if (p.getBoolean("pulito_370", false)) return
        val nTuo = p.getLong("tuo_f_n", 0L); val nAuto = p.getLong("auto_f_n", 0L)
        for (k in listOf("tuo_f", "auto_f")) for (x in listOf("_n", "_m", "_s")) e.remove(k + x)
        e.putBoolean("pulito_370", true)
        PharosLog.write(PharosLog.T_SPEED, "CAMMINO: ritmo imparato azzerato una volta (3.7.0) — $nTuo esempi del tuo passo e " +
            "$nAuto della voce dell'auto erano con la regola vecchia; l'ampiezza resta")
    }

    private fun giorno(p: SharedPreferences) {
        val e = p.edit()
        pulizia341(p, e)
        pulizia370(p, e)
        val g = oggi()
        val prima = p.getString("giorno", null)
        if (prima == g) { e.apply(); return }
        if (prima != null) {
            for (k in listOf("passi", "oss_s", "conf_ph", "conf_and", "and_giorno", "camm", "camm_s")) {
                e.putFloat("ieri_$k", p.getFloat("oggi_$k", if (k == "and_giorno") -1f else 0f))
                e.putFloat("oggi_$k", if (k == "and_giorno") -1f else 0f)
            }
            e.putString("ieri_giorno", prima)
        }
        e.putString("giorno", g)

        e.apply()
    }

    @Synchronized
    fun finestra(ctx: Context, es: RilevatoreCammino.Esito, passiAndroid: Int, inTragitto: Boolean, vGpsMs: Double) {
        try {
            val p = prefs(ctx)
            giorno(p)
            val e = p.edit()
            val pend = HashMap<String, Welford>()
            if (es.verdetto != RilevatoreCammino.Verdetto.NON_SO)
                e.putFloat("oggi_oss_s", p.getFloat("oggi_oss_s", 0f) + RilevatoreCammino.DURATA_S.toFloat())
            val now = System.currentTimeMillis()
            val autoCerta = inTragitto && vGpsMs.isFinite() && vGpsMs > V_AUTO_CERTA_MS

            var nSob = p.getLong("auto_sob_n", 0L); var maxSob = p.getFloat("auto_sob_max", 0f).toDouble()
            if (autoCerta && es.sobbalzoUna.isFinite() && es.sobbalzoUna >= 0.0) {
                nSob++; if (es.sobbalzoUna > maxSob) maxSob = es.sobbalzoUna
                e.putLong("auto_sob_n", nSob).putFloat("auto_sob_max", maxSob.toFloat())
            }
            RilevatoreCammino.sobbalzoMaxAuto = if (nSob >= MIN_FINESTRE_AUTO) maxSob else Double.NaN
            if (es.verdetto == RilevatoreCammino.Verdetto.CAMMINO && es.ampiezza > 0.0) {
                val lnA = ln(es.ampiezza)

                val passoMis = es.passoMisuratoHz
                if (autoCerta) {
                    aggiungiStat(p, e, "auto_amp", lnA, pend)
                    if (passoMis.isFinite()) aggiungiStat(p, e, "auto_f", passoMis, pend)
                } else {

                    e.putFloat("oggi_passi", p.getFloat("oggi_passi", 0f) + es.passiNuovi.toFloat())

                    if (passiAndroid >= 0 && es.finestreSenzaMisura == 0 && es.finestreRecuperate == 0) {
                        e.putFloat("oggi_conf_ph", p.getFloat("oggi_conf_ph", 0f) + es.passiNuovi.toFloat())
                        e.putFloat("oggi_conf_and", p.getFloat("oggi_conf_and", 0f) + passiAndroid.toFloat())
                    }
                    attesa.add(Campione(now, lnA, passoMis, inTragitto))
                }
            }
            maturaAttese(p, e, now, pend)
            e.apply()
            camminata(es, passiAndroid, autoCerta, p)
        } catch (t: Throwable) { PharosRuntime.errore("cammino.finestra", t) }
    }

    private class Camminata(val inizioSensMs: Long, val contaInizio: Long) {
        var fineSensMs = inizioSensMs; var finestre = 0
        var passi = 0.0; var passiVecchi = 0.0; var senzaMisura = 0; var android = 0; var androidValido = true
        val ritmi = ArrayList<String>(); val vecchi = ArrayList<String>(); val nonSo = ArrayList<String>()
    }
    private var corrente: Camminata? = null

    private fun camminata(es: RilevatoreCammino.Esito, passiAndroid: Int, autoCerta: Boolean, p: SharedPreferences) {
        val cammino = es.verdetto == RilevatoreCammino.Verdetto.CAMMINO && !autoCerta

        val aperta = corrente
        if (aperta != null && (es.tFineMs < aperta.fineSensMs || es.tFineMs - aperta.fineSensMs > BUCO_MAX_MS)) chiudiCamminata(p)
        if (cammino) {
            val nuova = corrente == null
            val c = corrente ?: Camminata(es.tFineMs - (es.finestreAccreditate.coerceAtLeast(1) * RilevatoreCammino.DURATA_S * 1000).toLong(),
                p.getLong("cont_ultimo", -1L)).also { corrente = it }

            p.edit().putFloat("oggi_camm", p.getFloat("oggi_camm", 0f) + (if (nuova) 1f else 0f))
                .putFloat("oggi_camm_s", p.getFloat("oggi_camm_s", 0f) +
                    (es.finestreAccreditate.coerceAtLeast(1) * RilevatoreCammino.DURATA_S).toFloat()).apply()
            c.fineSensMs = es.tFineMs
            c.finestre += es.finestreAccreditate.coerceAtLeast(1)
            c.passi += es.passiNuovi
            c.passiVecchi += es.passiVecchi
            c.senzaMisura += es.finestreSenzaMisura
            c.senzaMisura = (c.senzaMisura - es.finestreRecuperate).coerceAtLeast(0)
            if (passiAndroid >= 0) c.android += passiAndroid else c.androidValido = false
            if (c.ritmi.size < 60) c.ritmi.add(if (es.passoMisuratoHz.isFinite()) "%.2f".format(es.passoMisuratoHz) else "ns")
            if (c.vecchi.size < 60) c.vecchi.add("%.2f".format(es.fPassoHz))
            if (es.passoNonSo != null && c.nonSo.size < 5) c.nonSo.add(es.passoNonSo)
            return
        }

    }

    private const val BUCO_MAX_MS = 30_000L

    private fun chiudiCamminata(p: SharedPreferences) {
        val c = corrente ?: return
        corrente = null
        val ora = System.currentTimeMillis(); val el = android.os.SystemClock.elapsedRealtime()
        fun wall(t: Long) = SimpleDateFormat("HH:mm:ss", Locale.ITALY).format(Date(ora - (el - t)))
        val durS = (c.fineSensMs - c.inizioSensMs) / 1000.0
        val contaFine = p.getLong("cont_ultimo", -1L)
        val contaTxt = if (c.contaInizio >= 0L && contaFine >= c.contaInizio) "${contaFine - c.contaInizio}" else "n/d"
        PharosLog.write(PharosLog.T_SPEED, "CAMMINO RIEPILOGO: dalle ${wall(c.inizioSensMs)} alle ${wall(c.fineSensMs)} " +
            "(${"%.0f".format(durS)} s, ${c.finestre} finestre) · passi Φάρος ${"%.0f".format(c.passi)} " +
            "(${"%.2f".format(if (durS > 0) c.passi / durS else 0.0)}/s)" +
            (if (c.senzaMisura > 0) " · ${c.senzaMisura} finestre senza misura del passo NON contate (stima per difetto)" else "") +
            " · regola vecchia ${"%.0f".format(c.passiVecchi)} · " +
            "Android rilevatore ${if (c.androidValido) c.android.toString() else "n/d"} · Android contapassi $contaTxt " +
            "(arriva in ritardo: dato indicativo) · passo misurato [${c.ritmi.joinToString(" ")}] (ns = non so) · " +
            "vecchio [${c.vecchi.joinToString(" ")}]" +
            (if (c.nonSo.isNotEmpty()) " · non so: ${c.nonSo.joinToString(" | ")}" else ""))
    }

    private fun maturaAttese(p: SharedPreferences, e: SharedPreferences.Editor, now: Long, pend: HashMap<String, Welford>) {
        val it = attesa.iterator()
        while (it.hasNext()) {
            val c = it.next()
            if (now - c.wallMs >= FINESTRA_PARTENZA_MS) {
                aggiungiStat(p, e, "tuo_amp", c.lnAmp, pend)
                if (c.fPasso.isFinite()) aggiungiStat(p, e, "tuo_f", c.fPasso, pend)
                it.remove()
            }
        }
        while (attesa.size > 200) attesa.removeAt(0)
    }

    @Synchronized
    fun partenza(ctx: Context) {
        try {
            if (attesa.isEmpty()) return
            val p = prefs(ctx); val e = p.edit()
            val pend = HashMap<String, Welford>()
            val now = System.currentTimeMillis()
            var auto = 0; var dubbi = 0
            val it = attesa.iterator()
            while (it.hasNext()) {
                val c = it.next()
                if (now - c.wallMs <= FINESTRA_PARTENZA_MS) {
                    if (c.inTragitto) {
                        aggiungiStat(p, e, "auto_amp", c.lnAmp, pend)
                        if (c.fPasso.isFinite()) aggiungiStat(p, e, "auto_f", c.fPasso, pend)
                        auto++
                    }
                    else dubbi++
                    it.remove()
                }
            }
            e.apply()
            if (auto + dubbi > 0)
                PharosLog.write(PharosLog.T_SPEED, "CAMMINO: partenza subito dopo — $auto cammini diventano 'voce dell'auto', $dubbi scartati come dubbi")
        } catch (t: Throwable) { PharosRuntime.errore("cammino.partenza", t) }
    }

    @Synchronized
    fun contatore(ctx: Context, valore: Long) {
        try {
            val p = prefs(ctx)
            giorno(p)
            val e = p.edit()
            val base = p.getLong("cont_base", -1L); val ultimo = p.getLong("cont_ultimo", -1L)
            var giornoAnd = p.getFloat("oggi_and_giorno", -1f).let { if (it < 0f) 0f else it }

            if (!p.contains("cont_giorno")) { giornoAnd = 0f; e.putFloat("ieri_and_giorno", -1f) }

            val oraMs = android.os.SystemClock.elapsedRealtime()
            val ultimoMs = p.getLong("cont_ultimo_ms", -1L)
            val stessoGiorno = p.getString("cont_giorno", null) == oggi()

            val riavvio = ultimoMs > oraMs
            val dtS = if (riavvio) oraMs / 1000.0 else if (ultimoMs >= 0L) (oraMs - ultimoMs) / 1000.0 else -1.0
            val massimo = if (dtS >= 0.0) dtS * RilevatoreCammino.F0_MAX + 1.0 else -1.0
            val delta = when {
                base < 0L || ultimo < 0L -> -1L
                riavvio -> valore
                valore >= ultimo -> valore - ultimo
                else -> valore
            }
            if (delta >= 0L && stessoGiorno && delta <= massimo) giornoAnd += delta.toFloat()
            else if (delta > 0L) PharosLog.write(PharosLog.T_SPEED, "contapassi di Android: $delta passi NON attribuiti a oggi " +
                "(lettura precedente ${if (!stessoGiorno) "di un altro giorno" else "impossibile in ${"%.0f".format(dtS)} s"}" +
                (if (riavvio) ", dopo un riavvio del telefono" else "") + ") — riparto da qui")
            e.putFloat("oggi_and_giorno", giornoAnd).putLong("cont_ultimo", valore)
             .putLong("cont_ultimo_ms", oraMs).putString("cont_giorno", oggi())
            if (base < 0L) e.putLong("cont_base", valore)
            e.apply()
        } catch (t: Throwable) { PharosRuntime.errore("cammino.contatore", t) }
    }

    fun obiezioneArrivo(ctx: Context, ampiezza: Double): String? = try {
        val p = prefs(ctx)
        val tuo = stat(p, "tuo_amp"); val auto = stat(p, "auto_amp")
        if (tuo.n < MIN_ESEMPI || auto.n < MIN_ESEMPI || !(ampiezza > 0.0) || !tuo.sd.isFinite() || !auto.sd.isFinite()) null
        else {
            val x = ln(ampiezza)
            val zTuo = abs(x - tuo.media) / tuo.sd.coerceAtLeast(1e-3)
            val zAuto = abs(x - auto.media) / auto.sd.coerceAtLeast(1e-3)
            if (zAuto < zTuo) "somiglia alla voce dell'auto (z auto ${"%.1f".format(zAuto)} < z tuo passo ${"%.1f".format(zTuo)})" else null
        }
    } catch (_: Throwable) { null }

    @Synchronized
    fun stato(ctx: Context, permessoAndroid: Boolean): Map<String, Any?> = try {
        val p = prefs(ctx); giorno(p)
        val tuoA = stat(p, "tuo_amp"); val tuoF = stat(p, "tuo_f"); val autoA = stat(p, "auto_amp")
        val cal = java.util.Calendar.getInstance()
        val sGiorno = cal.get(java.util.Calendar.HOUR_OF_DAY) * 3600 + cal.get(java.util.Calendar.MINUTE) * 60 + cal.get(java.util.Calendar.SECOND)
        mapOf(
            "permesso" to permessoAndroid,
            "passiOggi" to p.getFloat("oggi_passi", 0f).toDouble(),
            "camminateOggi" to p.getFloat("oggi_camm", 0f).toInt(),
            "camminateOggiS" to p.getFloat("oggi_camm_s", 0f).toDouble(),
            "osservatoOggiS" to p.getFloat("oggi_oss_s", 0f).toDouble(),
            "secondiGiorno" to sGiorno.toDouble(),
            "androidOggi" to p.getFloat("oggi_and_giorno", -1f).toDouble(),
            "confPharos" to p.getFloat("oggi_conf_ph", 0f).toDouble(),
            "confAndroid" to p.getFloat("oggi_conf_and", 0f).toDouble(),
            "ieriGiorno" to (p.getString("ieri_giorno", "") ?: ""),
            "passiIeri" to p.getFloat("ieri_passi", 0f).toDouble(),
            "osservatoIeriS" to p.getFloat("ieri_oss_s", 0f).toDouble(),
            "androidIeri" to p.getFloat("ieri_and_giorno", -1f).toDouble(),
            "confPharosIeri" to p.getFloat("ieri_conf_ph", 0f).toDouble(),
            "confAndroidIeri" to p.getFloat("ieri_conf_and", 0f).toDouble(),
            "tuoN" to tuoA.n.toInt(),
            "tuoPassiS" to (if (tuoF.n > 0) tuoF.media else Double.NaN),
            "tuoAmp" to (if (tuoA.n > 0) exp(tuoA.media) else Double.NaN),
            "autoN" to autoA.n.toInt(),
            "autoAmp" to (if (autoA.n > 0) exp(autoA.media) else Double.NaN),
            "minEsempi" to MIN_ESEMPI,

            "sobAutoN" to p.getLong("auto_sob_n", 0L).toInt(),
            "sobAutoMax" to p.getFloat("auto_sob_max", 0f).toDouble(),
            "sobAutoMinN" to MIN_FINESTRE_AUTO.toInt()
        )
    } catch (t: Throwable) { PharosRuntime.errore("cammino.stato", t); emptyMap() }

    private const val MAX_SOSTA_GIORNO = 25
    private const val MAX_ALTRI_GIORNO = 15
    private const val GREZZO_MAX_BYTE = 1_500_000L
    @Volatile private var grezziGiorno = ""
    @Volatile private var grezziSosta = 0
    @Volatile private var grezziAltri = 0
    @Volatile private var ultimoGrezzoMs = -1L

    fun fileGrezzo(ctx: Context, vecchio: Boolean): java.io.File =
        java.io.File(java.io.File(ctx.applicationContext.filesDir, "grezzo"), if (vecchio) "grezzo-1.txt" else "grezzo.txt")

    @Synchronized
    fun grezzo(ctx: Context, motivo: String, es: RilevatoreCammino.Esito, finestre: List<Array<DoubleArray>>,
               vGpsMs: Double, sosta: Boolean) {
        try {
            if (finestre.size < RilevatoreCammino.FINESTRE) return
            val durataCasoMs = (RilevatoreCammino.FINESTRE * RilevatoreCammino.DURATA_S * 1000).toLong()
            if (ultimoGrezzoMs >= 0L && es.tFineMs >= ultimoGrezzoMs && es.tFineMs - ultimoGrezzoMs < durataCasoMs - 500L) return
            val g = oggi(); if (g != grezziGiorno) { grezziGiorno = g; grezziSosta = 0; grezziAltri = 0 }
            if (sosta) { if (grezziSosta >= MAX_SOSTA_GIORNO) return; grezziSosta++ }
            else { if (grezziAltri >= MAX_ALTRI_GIORNO) return; grezziAltri++ }
            ultimoGrezzoMs = es.tFineMs
            val dir = java.io.File(ctx.applicationContext.filesDir, "grezzo"); if (!dir.exists()) dir.mkdirs()
            val f = java.io.File(dir, "grezzo.txt")
            if (f.exists() && f.length() > GREZZO_MAX_BYTE) {
                val v = java.io.File(dir, "grezzo-1.txt"); if (v.exists()) v.delete(); f.renameTo(v)
            }
            val sb = StringBuilder()
            sb.append("GREZZO ora=").append(SimpleDateFormat("MM-dd HH:mm:ss", Locale.US).format(Date()))
              .append(" motivo=").append(motivo).append(if (sosta) " (sosta)" else "")
              .append(" terna=").append(String.format(Locale.US, "%.2f", es.terna))
              .append(" f0=").append(String.format(Locale.US, "%.3f", es.f0Hz))
              .append(" passo=").append(String.format(Locale.US, "%.3f", es.fPassoHz))
              .append(" passoMisurato=").append(if (es.passoMisuratoHz.isFinite()) String.format(Locale.US, "%.3f", es.passoMisuratoHz) else "n/d")
              .append(" amp=").append(String.format(Locale.US, "%.4f", es.ampiezza))
              .append(" ampMin=").append(String.format(Locale.US, "%.4f", es.ampiezzaMin))
              .append(" vGps=").append(if (vGpsMs.isFinite()) String.format(Locale.US, "%.2f", vGpsMs) else "n/d")
              .append(" fs=50 N=").append(RilevatoreCammino.N).append(" assi=x,y,z\n")
            for (fin in finestre) for (r in fin)
                sb.append(String.format(Locale.US, "%.4f %.4f %.4f ", r[0], r[1], r[2]))
            sb.append('\n')
            java.io.File(dir, "grezzo.txt").appendText(sb.toString())
        } catch (t: Throwable) { PharosRuntime.errore("cammino.grezzo", t) }
    }
}
