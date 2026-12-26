package com.pharosapp.pharos.motore30

import java.io.File
import java.io.FileWriter

object RegistroFaseA {

    private const val BYTE_MAX = 1_000_000L

    private const val FILE_MAX = 2

    private const val FILE_MAX_STORICO = 8

    private const val NOME = "faseA.txt"

    private val LOCK = Any()

    @Volatile private var cartella: File? = null

    @Volatile var righeScritte: Long = 0L
        private set

    fun init(dir: File) {
        synchronized(LOCK) {
            try {
                if (!dir.exists()) dir.mkdirs()
                cartella = if (dir.isDirectory) dir else null

                if (cartella != null) for (i in (FILE_MAX + 1)..FILE_MAX_STORICO) {
                    try { val v = File(dir, "faseA-$i.txt"); if (v.exists()) v.delete() } catch (_: Throwable) { }
                }
            } catch (t: Throwable) {
                cartella = null
            }
        }
    }

    fun pronto(): Boolean = cartella != null

    fun evento(testo: String) {
        scrivi("EVENTO ms=${System.currentTimeMillis()} " + testo.replace('\n', ' '))
    }

    fun scrivi(riga: String) {
        val dir = cartella ?: return
        synchronized(LOCK) {
            try {
                val f = File(dir, NOME)
                if (f.exists() && f.length() >= BYTE_MAX) ruota(dir, f)
                FileWriter(f, true).use { it.append(riga).append('\n') }
                righeScritte++
            } catch (t: Throwable) {

            }
        }
    }

    private fun ruota(dir: File, corrente: File) {
        try {
            val piuVecchio = File(dir, "faseA-$FILE_MAX.txt")
            if (piuVecchio.exists()) piuVecchio.delete()
            for (i in FILE_MAX - 1 downTo 1) {
                val da = File(dir, "faseA-$i.txt")
                if (da.exists()) da.renameTo(File(dir, "faseA-${i + 1}.txt"))
            }
            corrente.renameTo(File(dir, "faseA-1.txt"))
        } catch (t: Throwable) {

        }
    }

    fun stato(): String {
        val dir = cartella ?: return "registro fase A: non pronto"
        return try {
            val f = File(dir, NOME)
            val altri = (1..FILE_MAX).count { File(dir, "faseA-$it.txt").exists() }
            "registro fase A: ${righeScritte} righe scritte, " +
                "corrente ${if (f.exists()) f.length() / 1024 else 0} KB, " +
                "$altri file ruotati"
        } catch (t: Throwable) {
            "registro fase A: non leggibile"
        }
    }

    fun riga(
        tMs: Long,
        maturita: Maturita,
        famiglieAttive: Int,
        famiglieMute: Int,
        verdetto: Verdetto,
        gpsAffidabile: Boolean,
        gpsPresente: Boolean,
        velocitaGpsMs: Double,
        etichetta: Etichetta,
        diagnosticaR: DiagnosticaFamiglia?,
        diagnosticaA: DiagnosticaFamiglia?,
        diagnosticaLat: DiagnosticaFamiglia?,
        diagnosticaALong: DiagnosticaFamiglia?,
        diagnosticaT: DiagnosticaFamiglia?,
        tGrezzo: Double,
        aLongGrezzo: Double,
        grezzi: Map<Famiglia, Double> = emptyMap(),
        ombra: Map<String, Double> = emptyMap(),
        periodo: Long = 0L,
        tipoPeriodo: TipoPeriodo? = null,
        contesto: Int = -1,
        indipendenti: String = ""
    ): String {
        val gps = when {
            !gpsPresente -> "no"
            gpsAffidabile -> "si"
            else -> "incerto"
        }
        val v = if (gpsPresente && velocitaGpsMs.isFinite() && velocitaGpsMs >= 0.0)
            num(velocitaGpsMs) else "n/d"
        val et = when (etichetta) {
            Etichetta.VEICOLO -> "V"
            Etichetta.NON_VEICOLO -> "NV"
            Etichetta.NESSUNA -> "--"
        }
        fun diag(prefisso: String, d: DiagnosticaFamiglia?): String =
            if (d == null) "n$prefisso=n/d d$prefisso=n/d"
            else "n$prefisso=${num(d.nV)}/${num(d.nN)} d$prefisso=${num(d.dPrimo)} " +
                "i$prefisso=${num(d.nInfoV)}/${num(d.nInfoN)} k$prefisso=${d.kV}/${d.kN} " +
                "q$prefisso=${d.dPrimoPred?.let { num(it) } ?: "ignoto"}"
        val tg = if (tGrezzo.isFinite()) num(tGrezzo) else "muto"
        val cg = if (aLongGrezzo.isFinite()) num(aLongGrezzo) else "n/d"
        return "t=$tMs mat=$maturita fam=$famiglieAttive/$famiglieMute " +
            "L=${num(verdetto.lambda)} S=${num(verdetto.separazione)} " +
            "D=${num(verdetto.distanza)} ver=${verdetto.stato} " +
            "mot=${verdetto.motivo} gps=$gps v=$v et=$et " +
            "upd=${if (etichetta == Etichetta.NESSUNA) "no" else "si"} " +
            "${diag("R", diagnosticaR)} ${diag("A", diagnosticaA)} ${diag("L", diagnosticaLat)} " +
            "${diag("C", diagnosticaALong)} ${diag("T", diagnosticaT)} Tg=$tg Cg=$cg " +

            "raw=" + Famiglia.values().joinToString(",") { f -> "$f:" + (grezzi[f]?.let { if (it.isFinite()) String.format(java.util.Locale.US, "%.6g", it) else "n/d" } ?: "n/d") } +
            " per=$periodo${when (tipoPeriodo) { TipoPeriodo.TRAGITTO -> "T"; TipoPeriodo.INTERVALLO -> "I"; null -> "" }} ctx=$contesto" +

            (if (ombra.isEmpty()) "" else " sh=" + ombra.entries.joinToString(",") { (k, x) ->
                "$k:" + if (x.isFinite()) String.format(java.util.Locale.US, "%.4g", x) else "n/d" }) +
            (if (indipendenti.isEmpty()) "" else " ind=$indipendenti")
    }

    private fun num(x: Double): String =
        if (!x.isFinite()) "n/d" else String.format(java.util.Locale.US, "%.3f", x)
}
