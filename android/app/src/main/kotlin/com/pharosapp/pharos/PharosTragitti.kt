package com.pharosapp.pharos

import android.content.Context
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object PharosTragitti {

    private fun prefs(ctx: Context): SharedPreferences =
        ctx.applicationContext.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)

    fun riassumiMensile(p: SharedPreferences, arr: JSONArray, da: Int, a: Int) {
        p.edit().putString("flutter.sessionsMensili", mensiliConAggiunta(p, arr, da, a)).commit()
    }

    fun mensiliConAggiunta(p: SharedPreferences, arr: JSONArray, da: Int, a: Int): String {
        val mesi = try { JSONObject(p.getString("flutter.sessionsMensili", "{}") ?: "{}") } catch (_: Throwable) { JSONObject() }
        val fmt = SimpleDateFormat("yyyy-MM", Locale.US)
        for (i in da until a) {
            val o = arr.optJSONObject(i) ?: continue
            val start = o.optLong("start", 0L); if (start <= 0L) continue
            val k = fmt.format(Date(start))
            val m = mesi.optJSONObject(k) ?: JSONObject().put("n", 0).put("km", 0.0).put("maxKmh", 0.0)
            m.put("n", m.optInt("n", 0) + 1)
            m.put("km", String.format(Locale.US, "%.2f", m.optDouble("km", 0.0) + o.optDouble("km", 0.0)).toDouble())
            val mx = o.optDouble("maxKmh", Double.NaN)
            if (mx.isFinite()) m.put("maxKmh", maxOf(m.optDouble("maxKmh", 0.0), mx))
            mesi.put(k, m)
        }
        return mesi.toString()
    }

    fun azzera(ctx: Context, mantieniRiepilogo: Boolean): Boolean = try {
        synchronized(DriveService.LOCK) {
            val p = prefs(ctx)
            val arr = try { JSONArray(p.getString("flutter.sessions", "[]") ?: "[]") } catch (_: Throwable) { JSONArray() }

            val e = p.edit().remove("flutter.sessions")
            if (mantieniRiepilogo && arr.length() > 0) e.putString("flutter.sessionsMensili", mensiliConAggiunta(p, arr, 0, arr.length()))
            if (!mantieniRiepilogo) e.remove("flutter.sessionsMensili")
            if (!e.commit()) PharosRuntime.errore("tragitti.azzera", RuntimeException("commit=false"))
            PharosLog.write(PharosLog.T_USER, "STORICO AZZERATO: ${arr.length()} tragitti cancellati · riepilogo mensile " +
                (if (mantieniRiepilogo) "MANTENUTO (tragitti riportati nei totali)" else "CANCELLATO"))
            true
        }
    } catch (t: Throwable) { PharosRuntime.errore("tragitti.azzera", t); false }

    private class Riga(val start: Long, val end: Long, val dur: Int, val km: Double, val maxKmh: Double)

    fun pdf(ctx: Context, daMs: Long, aMs: Long, versione: String): File? = try {
        val it = PharosLingua.t(ctx, "it", "en") == "it"
        fun t(i: String, e: String) = if (it) i else e
        val p = prefs(ctx)
        val arr = try { JSONArray(p.getString("flutter.sessions", "[]") ?: "[]") } catch (_: Throwable) { JSONArray() }
        val righe = ArrayList<Riga>()
        var piuVecchio = Long.MAX_VALUE
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val s = o.optLong("start", 0L); if (s <= 0L) continue
            if (s < piuVecchio) piuVecchio = s
            if (s < daMs || s > aMs) continue
            righe.add(Riga(s, o.optLong("end", 0L), o.optInt("dur", 0), o.optDouble("km", 0.0),
                if (o.has("maxKmh")) o.optDouble("maxKmh", Double.NaN) else Double.NaN))
        }
        righe.sortBy { r -> r.start }
        val mesi = try { JSONObject(p.getString("flutter.sessionsMensili", "{}") ?: "{}") } catch (_: Throwable) { JSONObject() }
        val fmtMese = SimpleDateFormat("yyyy-MM", Locale.US)
        val meseDa = if (daMs > 0L) fmtMese.format(Date(daMs)) else "0000-00"
        val meseA = fmtMese.format(Date(aMs))
        val chiaviMesi = mesi.keys().asSequence().filter { k -> k >= meseDa && k <= meseA }.sorted().toList()

        val giorno = SimpleDateFormat("dd/MM/yyyy", Locale.ITALY)
        val ora = SimpleDateFormat("HH:mm", Locale.ITALY)
        val doc = PdfDocument()
        val W = 595; val H = 842; val M = 40
        val titolo = Paint().apply { isAntiAlias = true; textSize = 18f; typeface = Typeface.DEFAULT_BOLD; color = Color.BLACK }
        val testo = Paint().apply { isAntiAlias = true; textSize = 10f; color = Color.BLACK }
        val grassetto = Paint(testo).apply { typeface = Typeface.DEFAULT_BOLD }
        val piccolo = Paint().apply { isAntiAlias = true; textSize = 8f; color = Color.DKGRAY }
        val linea = Paint().apply { color = Color.LTGRAY; strokeWidth = 0.7f }
        val avvertenza = t("Velocità e distanze sono stime calcolate dal GPS del telefono: non sono misure certificate e non hanno valore legale. Φάρος $versione.",
                           "Speeds and distances are estimates calculated from the phone's GPS: they are not certified measurements and have no legal value. Φάρος $versione.")
        var nPagina = 0
        var pagina: PdfDocument.Page? = null
        var y = 0f
        fun chiudiPagina() {
            val pg = pagina ?: return
            val c = pg.canvas
            c.drawText(t("Stime GPS, non certificate, senza valore legale · Φάρος ", "GPS estimates, not certified, no legal value · Φάρος ") + versione,
                M.toFloat(), (H - 28).toFloat(), piccolo)
            c.drawText(t("Pagina", "Page") + " $nPagina", (W - M - 40).toFloat(), (H - 16).toFloat(), piccolo)
            doc.finishPage(pg)
            pagina = null
        }
        fun nuovaPagina() {
            chiudiPagina()
            nPagina++
            pagina = doc.startPage(PdfDocument.PageInfo.Builder(W, H, nPagina).create())
            y = M.toFloat() + 10f
        }
        fun spazio(h: Float) { if (pagina == null || y + h > H - 50) nuovaPagina() }
        fun scrivi(s: String, paint: Paint, x: Float = M.toFloat(), h: Float = 14f) {

            val parole = s.split(" "); var riga = ""
            for (w in parole) {
                val prova = if (riga.isEmpty()) w else "$riga $w"
                if (paint.measureText(prova) > (W - M) - x && riga.isNotEmpty()) {
                    spazio(h); pagina!!.canvas.drawText(riga, x, y, paint); y += h; riga = w
                } else riga = prova
            }
            if (riga.isNotEmpty()) { spazio(h); pagina!!.canvas.drawText(riga, x, y, paint); y += h }
        }

        nuovaPagina()
        scrivi(t("Φάρος — storico dei tragitti", "Φάρος — trip history"), titolo, h = 26f)
        val periodo = if (daMs > 0L) "${giorno.format(Date(daMs))} – ${giorno.format(Date(aMs))}" else t("tutti i tragitti", "all trips") + " (… – ${giorno.format(Date(aMs))})"
        scrivi(t("Periodo: ", "Period: ") + periodo, testo)
        scrivi(t("Esportato il ", "Exported on ") + "${giorno.format(Date())} ${ora.format(Date())} · " + t("versione ", "version ") + versione, testo, h = 20f)

        val totKm = righe.sumOf { r -> r.km }; val totMin = righe.sumOf { r -> r.dur.toLong() }
        scrivi(t("Totali del periodo", "Period totals"), grassetto)
        scrivi(t("Tragitti: ", "Trips: ") + righe.size + " · km: " + String.format(Locale.ITALY, "%.1f", totKm) +
            " · " + t("tempo di guida: ", "driving time: ") + "${totMin / 60} h ${totMin % 60} min", testo, h = 22f)

        val col = floatArrayOf(M.toFloat(), M + 85f, M + 145f, M + 205f, M + 275f, M + 345f)
        val intest = listOf(t("Data", "Date"), t("Inizio", "Start"), t("Fine", "End"), t("Durata", "Duration"), "km", t("Vel. max", "Max speed"))
        fun intestazioneTabella() {
            spazio(30f)
            for (k in intest.indices) pagina!!.canvas.drawText(intest[k], col[k], y, grassetto)
            y += 4f; pagina!!.canvas.drawLine(M.toFloat(), y, (W - M).toFloat(), y, linea); y += 12f
        }
        if (righe.isEmpty()) scrivi(t("Nessun tragitto dettagliato in questo periodo.", "No detailed trips in this period."), testo)
        else {
            intestazioneTabella()
            for (r in righe) {
                if (y + 14f > H - 50) { nuovaPagina(); intestazioneTabella() }
                val c = pagina!!.canvas
                c.drawText(giorno.format(Date(r.start)), col[0], y, testo)
                c.drawText(ora.format(Date(r.start)), col[1], y, testo)
                c.drawText(if (r.end > 0L) ora.format(Date(r.end)) else "N/A", col[2], y, testo)
                c.drawText("${r.dur} min", col[3], y, testo)
                c.drawText(String.format(Locale.ITALY, "%.2f", r.km), col[4], y, testo)
                c.drawText(if (r.maxKmh.isFinite() && r.maxKmh > 0.0) "${Math.round(r.maxKmh)} km/h" else "N/A", col[5], y, testo)
                y += 14f
            }
        }

        if (chiaviMesi.isNotEmpty()) {
            y += 10f
            scrivi(t("Riepilogo mensile", "Monthly summary"), grassetto)
            if (piuVecchio != Long.MAX_VALUE && daMs < piuVecchio)
                scrivi(t("Per i mesi precedenti al ", "For months before ") + fmtMese.format(Date(piuVecchio)) +
                    t(" sono disponibili solo i totali mensili.", " only monthly totals are available."), piccolo)
            val cm = floatArrayOf(M.toFloat(), M + 100f, M + 180f, M + 260f)
            spazio(30f)
            listOf(t("Mese", "Month"), t("Tragitti", "Trips"), "km", t("Vel. max", "Max speed")).forEachIndexed { k, s -> pagina!!.canvas.drawText(s, cm[k], y, grassetto) }
            y += 4f; pagina!!.canvas.drawLine(M.toFloat(), y, (W - M).toFloat(), y, linea); y += 12f
            for (k in chiaviMesi) {
                val m = mesi.optJSONObject(k) ?: continue
                spazio(14f)
                val c = pagina!!.canvas
                c.drawText(k, cm[0], y, testo)
                c.drawText(m.optInt("n", 0).toString(), cm[1], y, testo)
                c.drawText(String.format(Locale.ITALY, "%.1f", m.optDouble("km", 0.0)), cm[2], y, testo)
                val mx = m.optDouble("maxKmh", 0.0)
                c.drawText(if (mx > 0.0) "${Math.round(mx)} km/h" else "N/A", cm[3], y, testo)
                y += 14f
            }
            scrivi(t("Il riepilogo mensile conserva i totali dei tragitti usciti dallo storico dettagliato (o riportati all'azzeramento).",
                     "The monthly summary keeps the totals of trips that left the detailed history (or were kept at reset)."), piccolo)
        }
        y += 10f
        scrivi(avvertenza, piccolo, h = 11f)
        chiudiPagina()
        val dir = File(ctx.cacheDir, "diario").apply { mkdirs() }
        try { dir.listFiles()?.forEach { f -> f.delete() } } catch (_: Exception) { }
        val nome = "pharos-tragitti-" + SimpleDateFormat("yyyyMMdd-HHmm", Locale.US).format(Date()) + ".pdf"
        val out = File(dir, nome)
        FileOutputStream(out).use { s -> doc.writeTo(s) }
        doc.close()
        PharosLog.write(PharosLog.T_USER, "TRAGITTI ESPORTATI in PDF: ${righe.size} tragitti, ${chiaviMesi.size} mesi di riepilogo")
        out
    } catch (t: Throwable) { PharosRuntime.errore("tragitti.pdf", t); null }
}
