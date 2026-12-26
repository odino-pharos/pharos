package com.pharosapp.pharos

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock

class RipartenzaJob : JobService() {

    override fun onStartJob(params: JobParameters?): Boolean {
        try {
            val app = applicationContext
            PharosRuntime.avvia(app, "controllo-periodico")
            esegui(app)
        } catch (t: Throwable) {
            PharosRuntime.errore("job.ripartenza", t)
        }
        return false
    }

    override fun onStopJob(params: JobParameters?): Boolean = false

    companion object {
        private const val JOB_ID = 90210
        private const val PERIODO_MS = 15L * 60_000L
        private const val PREF = "pharos_ripartenza"
        private const val K_SPENTA_MS = "avviso_spenta_ms"

        private const val K_RICHIESTA_MONO = "richiesta_mono_ms"
        private const val K_RICHIESTA_ACC = "richiesta_accensione"
        private const val ID_SPENTA = 4104
        private const val ID_RIFIUTO = 4111
        private const val K_RIFIUTO_MS = "avviso_rifiuto_guardiano_ms"
        private const val SILENZIO_SPENTA_MS = 24L * 3600_000L

        fun pianifica(ctx: Context) {
            try {
                val app = ctx.applicationContext
                val js = app.getSystemService(Context.JOB_SCHEDULER_SERVICE) as? JobScheduler ?: return
                if (js.allPendingJobs.any { it.id == JOB_ID }) return
                val info = JobInfo.Builder(JOB_ID, ComponentName(app, RipartenzaJob::class.java))
                    .setPeriodic(PERIODO_MS)
                    .setPersisted(true)
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_NONE)
                    .build()
                val r = js.schedule(info)
                PharosLog.write(PharosLog.T_RT, "CONTROLLO PERIODICO: " +
                    (if (r == JobScheduler.RESULT_SUCCESS) "programmato ogni ${PERIODO_MS / 60_000L} minuti (persistente: sopravvive allo spegnimento)"
                     else "NON programmato (il sistema ha rifiutato)"))
            } catch (t: Throwable) {
                PharosLog.write(PharosLog.T_ERR, "CONTROLLO PERIODICO: non programmabile (${t.javaClass.simpleName})")
            }
        }

        private fun viva(app: Context): Boolean {
            val p = app.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            val age = AutoStartService.beatAgeMs(p)
            return AutoStartService.running || DriveService.isRunning || (age >= 0L && age <= AutoStartService.HEARTBEAT_MS * 3)
        }

        fun esegui(app: Context) {
            val p = app.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
            val attivo = try { p.getBoolean(AutoStartService.PREF_ENABLED, false) } catch (_: Throwable) { false }

            try { PharosRuntime.controllaVpnOrfana(app, "controllo-periodico") } catch (_: Throwable) { }

            if (attivo && PharosAvvio.terminataQuestaAccensione(app)) {
                if (!terminaScritto) {
                    terminaScritto = true
                    PharosLog.write(PharosLog.T_RT, "CONTROLLO PERIODICO: Sentinella fermata dall'utente (Termina) — non la riaccendo fino alla riapertura dell'app o al riavvio")
                }
                PharosSalute.periodico(app)
                return
            }
            if (attivo && !viva(app)) {

                if (!PharosLegale.accettato(app)) { PharosLegale.avvioRifiutato(app, "CONTROLLO PERIODICO"); return }

                if (!PharosSalute.posizioneConcessa(app)) {
                    PharosLog.write(PharosLog.T_RT, "CONTROLLO PERIODICO: NON riaccendo la Sentinella — manca il permesso di posizione (lo segnala il controllo di salute)")
                    PharosSalute.periodico(app)
                    return
                }
                val age = AutoStartService.beatAgeMs(p)
                PharosLog.write(PharosLog.T_RT, "CONTROLLO PERIODICO: la Sentinella non e' viva (battito " +
                    (if (age < 0L) "mai scritto" else "${age / 1000} s fa") + ") — provo a riaccenderla")

                val pr = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                val ora = SystemClock.elapsedRealtime()
                val acc = PharosAvvio.idAccensione(app)

                val rich = if (PharosAvvio.stessoBoot(pr.getString(K_RICHIESTA_ACC, null), acc)) pr.getLong(K_RICHIESTA_MONO, -1L) else -1L
                if (rich in 0..ora && (age < 0L || age > ora - rich)) {
                    PharosLog.write(PharosLog.T_ERR, "CONTROLLO PERIODICO: l'avvio chiesto ${(ora - rich) / 60_000} min fa non ha prodotto " +
                        "nessun battito — Android lo ha accettato ma la Sentinella non e' partita: avviso all'utente")

                    avvisoSpenta(app)
                }

                pr.edit().putLong(K_RICHIESTA_MONO, ora).putString(K_RICHIESTA_ACC, acc).commit()
                try {
                    val i = Intent(app, AutoStartService::class.java).apply { action = AutoStartService.ACTION_START }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) app.startForegroundService(i) else app.startService(i)
                    PharosAvvio.ripartitaDalControllo(app)

                    PharosLog.write(PharosLog.T_RT, "CONTROLLO PERIODICO: avvio della Sentinella chiesto al sistema (conferma al primo battito)")
                } catch (t: Throwable) {
                    PharosLog.write(PharosLog.T_ERR, "CONTROLLO PERIODICO: il sistema ha RIFIUTATO l'avvio (${t.javaClass.simpleName}) — avviso all'utente")
                    avvisoSpenta(app)
                }

                return
            }
            PharosSalute.periodico(app)
        }

        fun avvisaAvvioRifiutato(app: Context) = avvisoSpenta(app)

        fun avvisaGuardianoRifiutato(app: Context) {
            try {
                val pr = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                val now = System.currentTimeMillis(); val ult = pr.getLong(K_RIFIUTO_MS, 0L)
                if (ult > 0L && now >= ult && now - ult < SILENZIO_SPENTA_MS) return
                PharosAvvisi.mostra(app, ID_RIFIUTO,
                    PharosLingua.t(app, "Φάρος non è potuta partire", "Φάρος could not start"),
                    PharosLingua.t(app, "Android non ha lasciato partire Φάρος: i dati NON sono bloccati. A veicolo fermo, apri Φάρος.",
                        "Android did not let Φάρος start: data is NOT blocked. When the vehicle is stopped, open Φάρος."))
                pr.edit().putLong(K_RIFIUTO_MS, now).apply()
            } catch (_: Throwable) { }
        }
        fun togliAvvisoGuardianoRifiutato(app: Context) {
            try {
                val pr = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                if (pr.getLong(K_RIFIUTO_MS, 0L) == 0L) return
                PharosAvvisi.togli(app, ID_RIFIUTO)
                pr.edit().remove(K_RIFIUTO_MS).apply()
            } catch (_: Throwable) { }
        }

        private fun avvisoSpenta(app: Context) {
            try {
                val pr = app.getSharedPreferences(PREF, Context.MODE_PRIVATE)
                val now = System.currentTimeMillis(); val ult = pr.getLong(K_SPENTA_MS, 0L)
                if (ult > 0L && now >= ult && now - ult < SILENZIO_SPENTA_MS) return

                val age = AutoStartService.beatAgeMs(app.getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE))
                val dopoRiavvio = age > SystemClock.elapsedRealtime()
                PharosAvvisi.mostra(app, ID_SPENTA,
                    PharosLingua.t(app, "Φάρος non è in ascolto", "Φάρος is not listening"),
                    if (dopoRiavvio) PharosLingua.t(app, "Dopo il riavvio del telefono Φάρος non è ripartita da sola. Tocca qui per riattivarla.",
                        "After the phone restarted, Φάρος did not restart by itself. Tap here to turn it back on.")
                    else PharosLingua.t(app, "Android ha fermato Φάρος e non l'ha lasciata ripartire. Tocca qui per riattivarla.",
                        "Android stopped Φάρος and did not let it restart. Tap here to turn it back on."))
                pr.edit().putLong(K_SPENTA_MS, now).apply()
                avvisoSpentaMostrato = true
            } catch (_: Throwable) { }
        }

        fun togliAvvisoSpenta(app: Context) {
            PharosAvvisi.togli(app, ID_SPENTA)

            try { app.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().remove(K_SPENTA_MS).apply() } catch (_: Throwable) { }
        }
        @Volatile private var terminaScritto = false

        @Volatile var avvisoSpentaMostrato = false
    }
}
