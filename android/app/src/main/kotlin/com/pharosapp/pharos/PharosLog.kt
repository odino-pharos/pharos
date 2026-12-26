package com.pharosapp.pharos

import android.content.Context
import android.os.Build
import android.os.SystemClock
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PharosLog {

    @Volatile private var intestazioneScritta = false

    const val PHAROS_BUILD = "3.8.7"

    private const val FILE_NAME = "pharos-diario.txt"

    private val MAX_LINES = if (PharosVersione.PLAY) 400 else 8000

    const val T_LIFE  = "VITA"
    const val T_STATE = "STATO"
    const val T_USER  = "UTENTE"
    const val T_TEST  = "TEST"
    const val T_BEAT  = "BATT"
    const val T_GUARD = "GUARD"
    const val T_GPS   = "GPS"
    const val T_SPEED = "VELOC"
    const val T_VPN   = "VPN"
    const val T_ERR   = "ERR"
    const val T_RT    = "RUNTIME"

    private val LOCK = Any()
    private var logFile: File? = null
    private var lineCount = 0

    private var lineCountOld = 0
    private const val FILE_OLD = "pharos-diario-1.txt"
    private var beatCounter = 0

    private var appCtx: Context? = null

    private const val PREF_KILLS   = "flutter.pharosKillCount"
    private const val PREF_DROPPED = "flutter.pharosDroppedLines"
    private const val PREF_TRIPS   = "flutter.pharosTripCount"

    private val stamp = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    private fun ts(d: Date): String = try {
        synchronized(stamp) { stamp.format(d) }
    } catch (_: Throwable) { "??-?? ??:??:??.???" }

    fun init(ctx: Context) {
        synchronized(LOCK) {
            if (logFile != null) return
            try {
                appCtx = ctx.applicationContext
                val f = File(ctx.applicationContext.filesDir, FILE_NAME)
                if (!f.exists()) f.createNewFile()
                logFile = f
                lineCount = countLines(f)
                lineCountOld = countLines(File(ctx.applicationContext.filesDir, FILE_OLD))
            } catch (_: Throwable) {
                logFile = null
            }
        }
    }

    private fun prefs() = try {
        appCtx?.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
    } catch (_: Throwable) { null }

    private fun readCounter(key: String): Long =
        try { prefs()?.getLong(key, 0L) ?: 0L } catch (_: Throwable) { 0L }

    private fun bumpCounter(key: String, by: Long): Long {
        return try {
            val p = prefs() ?: return 0L
            val v = p.getLong(key, 0L) + by
            p.edit().putLong(key, v).apply()
            v
        } catch (_: Throwable) { 0L }
    }

    fun guardSeparator(n: Long) {
        write(T_LIFE, "══════ GUARDIANO ACCESO #$n ══════")
    }

    fun nextGuardNumber(): Long = bumpCounter(PREF_TRIPS, 1L)

    fun recordKill(chi: String) {
        val tot = bumpCounter(PREF_KILLS, 1L)
        write(T_LIFE, "$chi — UCCISO DAL SISTEMA (kill totali su questo telefono: $tot)")
    }

    fun killCount(): Long = readCounter(PREF_KILLS)

    fun sessionHeader(ctx: Context) {
        init(ctx)
        try {

            val build = try {
                val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
                else @Suppress("DEPRECATION") pi.versionCode.toLong()
            } catch (_: Throwable) { -1L }

            write(T_LIFE, if (intestazioneScritta) "───── app riaperta (processo gia' vivo) ─────"
                          else "───── avvio processo ─────")
            intestazioneScritta = true
            write(T_LIFE, "Φάρος $PHAROS_BUILD+$build · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
            write(T_LIFE, "${Build.MANUFACTURER} ${Build.MODEL}")
            val k = killCount()
            val d = readCounter(PREF_DROPPED)
            write(T_LIFE, "storico telefono: $k kill di sistema · $d righe di diario scartate")
        } catch (_: Throwable) {}
    }

    private var ripetutaTag = ""
    private var ripetutaMsg = ""
    private var ripetutaConteggio = 0
    private var ripetutaPrimoMs = 0L

    private fun scaricaRipetute(f: java.io.File, oraMs: Long, upS: Long) {
        if (ripetutaConteggio <= 0) return
        val durataS = (oraMs - ripetutaPrimoMs) / 1000
        val riga = "${ts(Date(oraMs))} [${upS}s] $ripetutaTag: " +
            "(identica alle precedenti: ripetuta ${ripetutaConteggio + 1} volte in ${durataS}s) " +
            "$ripetutaMsg\n"
        f.appendText(riga)
        lineCount++
        ripetutaConteggio = 0; ripetutaTag = ""; ripetutaMsg = ""
    }

    fun write(tag: String, msg: String) {

        if (PharosVersione.PLAY && !evento(tag, msg)) return
        val f = synchronized(LOCK) { logFile } ?: return
        try {
            val now = System.currentTimeMillis()

            val up = SystemClock.elapsedRealtime() / 1000
            synchronized(LOCK) {
                if (tag == ripetutaTag && msg == ripetutaMsg) {

                    ripetutaConteggio++
                    return
                }

                scaricaRipetute(f, now, up)
                f.appendText("${ts(Date(now))} [${up}s] $tag: $msg\n")
                lineCount++
                ripetutaTag = tag; ripetutaMsg = msg
                ripetutaConteggio = 0; ripetutaPrimoMs = now
                if (lineCount >= MAX_LINES / 2) ruota(f)
                if (importante(tag, msg)) riassunto(f, "${ts(Date(now))} [${up}s] $tag: $msg\n")
            }
        } catch (_: Throwable) {

        }
    }

    private const val RIASSUNTO_MAX_BYTE = 600_000L
    private val PAROLE_RIASSUNTO = listOf(
        "avvio processo", "BootReceiver", "GUARDIANO ACCESO", "Sentinella IN ASCOLTO", "Sentinella SPENTA",
        "IDLE → DRIVING", "tragitto SALVATO", "CHIUSURA AUTOMATICA", "ARRIVO", "FINE GUIDA", "TERMINA",
        "BLOCCO DATI", "GESTO D'EMERGENZA", "BARRA ROSSA", "PAUSA", "AVVISO", "PARACADUTE", "CAMMINO DIMOSTRATO",
        "app APERTA", "Protezione interrotta", "AUTODIAGNOSI", "RIARMO", "RIFIUTATO", "verifica GPS CONCLUSA esito=CONFERMATO",
        "arrivo verificato", "RETE D'ARRIVO", "NON chiudo il tragitto", "CRITERIO NUOVO")

    private val TAG_EVENTO = setOf(T_LIFE, T_STATE, T_USER, T_VPN, T_ERR, T_RT, T_GUARD, T_TEST)
    private fun evento(tag: String, msg: String): Boolean = tag in TAG_EVENTO || importante(tag, msg)

    private fun importante(tag: String, msg: String): Boolean =
        tag == T_RT || tag == T_ERR || PAROLE_RIASSUNTO.any { msg.contains(it) }

    private fun riassunto(diario: File, riga: String) {
        try {
            val dir = File(diario.parentFile, "riassunto"); if (!dir.exists()) dir.mkdirs()
            val f = File(dir, "riassunto.txt")
            if (f.exists() && f.length() > RIASSUNTO_MAX_BYTE) {
                val vecchio = File(dir, "riassunto-1.txt")
                if (vecchio.exists()) vecchio.delete()
                f.renameTo(vecchio)
            }
            File(dir, "riassunto.txt").appendText(riga)
        } catch (_: Throwable) { }
    }

    fun fileRiassunto(ctx: Context, vecchio: Boolean): File =
        File(File(ctx.applicationContext.filesDir, "riassunto"), if (vecchio) "riassunto-1.txt" else "riassunto.txt")

    fun chiudiRipetute() {
        val f = synchronized(LOCK) { logFile } ?: return
        try {
            synchronized(LOCK) {
                scaricaRipetute(f, System.currentTimeMillis(),
                    SystemClock.elapsedRealtime() / 1000)
            }
        } catch (_: Throwable) { }
    }

    fun beat(msg: String) {
        val n = synchronized(LOCK) { ++beatCounter }
        if (n % 10 == 1) write(T_BEAT, msg)
    }

    fun read(): String {
        val f = synchronized(LOCK) { logFile } ?: return ""

        chiudiRipetute()
        return try {

            val vecchio = File(f.parentFile, FILE_OLD)
            val corpo = (if (vecchio.exists()) vecchio.readText() else "") + f.readText()
            val c = appCtx
            val testa = if (c != null) {
                val build = try {
                    val pi = c.packageManager.getPackageInfo(c.packageName, 0)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
                    else @Suppress("DEPRECATION") pi.versionCode.toLong()
                } catch (_: Throwable) { -1L }
                buildString {
                    append("═══ Φάρος — diario tecnico ═══\n")
                    append("versione : $PHAROS_BUILD+$build\n")
                    append("telefono : ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
                    append("esportato: ${ts(Date())}\n")
                    append("storico  : ${killCount()} kill di sistema · ${readCounter(PREF_DROPPED)} righe scartate\n")
                    append("righe    : ${size()} (tetto $MAX_LINES)\n")
                    append("═══════════════════════════════\n\n")
                }
            } else ""
            testa + corpo
        } catch (_: Throwable) { "" }
    }

    fun size(): Int = synchronized(LOCK) { lineCount + lineCountOld }

    fun fileDiario(ctx: Context, vecchio: Boolean): File =
        File(ctx.applicationContext.filesDir, if (vecchio) FILE_OLD else FILE_NAME)

    fun intestazioneEsportazione(): String {
        val c = appCtx ?: return ""
        val build = try {
            val pi = c.packageManager.getPackageInfo(c.packageName, 0)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
            else @Suppress("DEPRECATION") pi.versionCode.toLong()
        } catch (_: Throwable) { -1L }
        return buildString {
            append("═══ Φάρος — diario tecnico ═══\n")
            append("versione : $PHAROS_BUILD+$build\n")
            append("telefono : ${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
            append("esportato: ${ts(Date())}\n")
            append("storico  : ${killCount()} kill di sistema · ${readCounter(PREF_DROPPED)} righe scartate\n")
            append("righe    : ${size()} (tetto $MAX_LINES, due file a rotazione)\n")
            append("═══════════════════════════════\n\n")
        }
    }

    fun clear() {
        val f = synchronized(LOCK) { logFile } ?: return
        try {
            synchronized(LOCK) {
                f.writeText("")
                try { File(f.parentFile, FILE_OLD).delete() } catch (_: Throwable) { }
                lineCount = 0
                lineCountOld = 0
                beatCounter = 0
            }
        } catch (_: Throwable) {}
    }

    private fun countLines(f: File): Int =
        try { if (f.length() == 0L) 0 else f.readLines().size } catch (_: Throwable) { 0 }

    private fun ruota(f: File) {
        try {
            val vecchio = File(f.parentFile, FILE_OLD)
            val scartate = if (vecchio.exists()) lineCountOld else 0
            if (vecchio.exists()) vecchio.delete()
            if (!f.renameTo(vecchio)) return
            f.createNewFile()
            lineCountOld = lineCount
            lineCount = 0
            val totale = if (scartate > 0) bumpCounter(PREF_DROPPED, scartate.toLong()) else readCounter(PREF_DROPPED)

            f.appendText("${ts(Date())} [-] DIARIO: rotazione — le $lineCountOld righe precedenti sono nel file -1; " +
                "scartate $scartate righe più vecchie (totale da sempre: $totale)\n")
            lineCount = 1
        } catch (_: Throwable) { }
    }
}
