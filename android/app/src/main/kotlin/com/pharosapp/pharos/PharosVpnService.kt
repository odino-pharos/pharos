package com.pharosapp.pharos

import android.app.*
import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkAddress
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import androidx.core.app.NotificationCompat
import com.pharosapp.pharos.logic.PharosRete

class PharosVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.example.sereno.VPN_START"
        const val ACTION_STOP  = "com.example.sereno.VPN_STOP"

        const val PHAROS_BUILD = "3.8.7"

        const val CH_ID        = "pharos_vpn_ch"
        const val NOTIF_ID     = 1002

        @Volatile var running = false

        @Volatile var stato: String = "spenta"

        @Volatile var ultimoEsito: String = ""

        @Volatile var approvate: List<String> = emptyList()

        val NAV_PACKAGES: List<String> get() = PharosRete.NAVIGAZIONE
    }

    private var tun: ParcelFileDescriptor? = null

    override fun onCreate() {
        super.onCreate()

        PharosRuntime.avvia(this, "servizio-vpn")
        PharosRuntime.evento("VPN: onCreate")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent == null) {

            if (!DriveService.isRunning || !DriveService.vpnActive) {
                PharosRuntime.evento("VPN: RIGENERATA dal sistema (intent nullo) senza un Guardiano che la voglia: e' orfana, non la riaccendo")
                stato = "orfana-spenta"; ultimoEsito = "rigenerata senza Guardiano: spenta"

                try { createChannel(); startForeground(NOTIF_ID, buildNotif()) }
                catch (t: Throwable) { PharosRuntime.errore("vpn.startForeground(rinascita)", t) }
                running = false
                try { tun?.close() } catch (t: Throwable) { PharosRuntime.errore("vpn.tun.close(rinascita)", t) }
                tun = null
                try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (t: Throwable) { PharosRuntime.errore("vpn.stopForeground(rinascita)", t) }
                try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (t: Throwable) { PharosRuntime.errore("vpn.cancelNotif(rinascita)", t) }
                stopSelf()
                return START_NOT_STICKY
            }
            PharosRuntime.evento("VPN: RIGENERATA dal sistema con il Guardiano vivo: riaccendo")
        }
        when (intent?.action) {
            ACTION_STOP -> { stopVpn(); return START_NOT_STICKY }
            ACTION_START, null -> startVpn()
            else -> {

                if (tun != null && DriveService.isRunning && DriveService.vpnActive) {
                    PharosRuntime.evento("VPN: avvio esterno (azione ${intent.action}) durante la guida — ignorato, il blocco resta")
                    return START_STICKY
                }

                PharosRuntime.evento("VPN: avvio non chiesto dal Guardiano (azione ${intent.action}) — non accendo il blocco")
                stato = "orfana-spenta"; ultimoEsito = "avvio esterno (${intent.action}): spenta"
                try { createChannel(); startForeground(NOTIF_ID, buildNotif()) }
                catch (t: Throwable) { PharosRuntime.errore("vpn.startForeground(esterno)", t) }
                stopVpn(); return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun startVpn() {
        if (tun != null) { running = true; stato = "attiva"; return }
        stato = "avvio"
        PharosRuntime.evento("VPN: richiesta di establish")

        try {

            createChannel()
            startForeground(NOTIF_ID, buildNotif())

            val altraPrima = PharosAvvisi.altraVpnAttiva(this) == true
            if (VpnService.prepare(this) != null) {
                PharosAvvisi.registraConsenso(this, false)
                throw IllegalStateException("consenso VPN mancante o altra VPN sempre attiva")
            }
            val b = Builder()
                .setSession(PharosLingua.t(this, "Φάρος — blocco dati durante la guida", "Φάρος — data block while driving"))
                .addAddress("10.33.33.1", 32)
                .addAddress("fd00:33:33::1", 128)
                .addDnsServer("10.33.33.1")
                .setMtu(1500)
                .setBlocking(false)

            val locale = sottoreteAttiva()
            var rotteApplicate = 0
            if (locale != null) {
                val fuori = PharosRete.rotteEscludendo(locale.first, locale.second)
                for (r in fuori) {
                    try { b.addRoute(r.indirizzo, r.prefisso); rotteApplicate++ }
                    catch (_: Exception) { }
                }
            }

            val eccezioneRiuscita = locale != null &&
                rotteApplicate == PharosRete.rotteEscludendo(locale.first, locale.second).size &&
                rotteApplicate > 0
            if (!eccezioneRiuscita) {
                try { b.addRoute("0.0.0.0", 0) } catch (_: Exception) { }
            }

            try { b.addRoute("::", 0) } catch (_: Exception) { }

            try { b.addDisallowedApplication(packageName) } catch (_: Exception) {}

            val ia = try {
                getSharedPreferences("FlutterSharedPreferences", android.content.Context.MODE_PRIVATE)
                    .getBoolean("flutter.assistentiIA", true)
            } catch (_: Exception) { true }

            val riconosciute = try { PharosRiconoscimento.rileva(this) } catch (t: Throwable) {
                PharosRuntime.errore("vpn.riconoscimento", t); null
            }
            val liberi = PharosRete.esenti(approvate, ia,
                automatici = PharosRete.automaticiAmmessi(riconosciute?.liberi ?: emptyList(), ia),
                vetoAutomatici = riconosciute?.veto ?: emptyList())
            var esentiApplicati = 0; var esentiAssenti = 0
            for (pkg in liberi) {
                try { b.addDisallowedApplication(pkg); esentiApplicati++ } catch (_: Exception) {

                    esentiAssenti++
                }
            }

            tun = b.establish()
            running = (tun != null)
            if (tun == null) {

                stato = "fallita"; ultimoEsito = "establish() ha restituito null (consenso VPN mancante o revocato)"
                PharosAvvisi.registraConsenso(this, false)
                PharosRuntime.evento("VPN: establish FALLITO: restituito null (consenso VPN mancante o revocato)")
                try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (t: Throwable) { PharosRuntime.errore("vpn.stopForeground(null)", t) }
                try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (t: Throwable) { PharosRuntime.errore("vpn.cancelNotif(null)", t) }
                stopSelf()
                return
            }
            stato = "attiva"; ultimoEsito = "ok"
            PharosAvvisi.registraConsenso(this, true)
            PharosRuntime.evento("VPN: establish riuscito")
            PharosAvvisi.bloccoDatiTornato(this)
            PharosAvvisi.altraVpnSpentaDaNoi(this, altraPrima)
            PharosLog.write(PharosLog.T_VPN, if (riconosciute != null) PharosRiconoscimento.rigaDiario(riconosciute, PharosVersione.PLAY)
                else "RICONOSCIMENTO AUTOMATICO non riuscito: vale solo l'elenco scritto")

            if (riconosciute != null && riconosciute.veto.isNotEmpty()) {
                val applicato = PharosRete.vetoAutomaticoApplicato(riconosciute.veto, approvate, ia)
                val scavalcato = PharosRete.vetoAutomaticoScavalcato(riconosciute.veto, approvate, ia)
                PharosLog.write(PharosLog.T_VPN,
                    if (PharosVersione.PLAY) "VETO AUTOMATICO: applicato=${applicato.size} · non applicato perché deciso libero per nome=${scavalcato.size}"
                    else "VETO AUTOMATICO: applicato=${applicato.size} $applicato · non applicato perché deciso libero per nome=${scavalcato.size} $scavalcato")
            }
            PharosLog.write(PharosLog.T_VPN,
                "VPN avviata · liberi applicati=$esentiApplicati (assenti dal telefono $esentiAssenti, elenco ${liberi.size}) · assistenti IA ${if (ia) "liberi" else "bloccati"} · " +
                if (eccezioneRiuscita)
                    "rete locale ${locale!!.first}/${locale.second} ESENTE ($rotteApplicate rotte)"
                else "nessuna eccezione locale: tutto nel tunnel"
            )
        } catch (e: Exception) {
            tun = null
            running = false
            stato = "fallita"; ultimoEsito = "eccezione ${e.javaClass.simpleName}"
            PharosRuntime.evento("VPN: establish FALLITO: eccezione ${e.javaClass.simpleName}: ${(e.message ?: "-").replace('\n', ' ').take(80)}")
            try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (t: Throwable) { PharosRuntime.errore("vpn.stopForeground(eccezione)", t) }
            try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Throwable) {}
            stopSelf()
        }
    }

    private fun sottoreteAttiva(): Pair<String, Int>? {
        try {
            val cm = getSystemService(ConnectivityManager::class.java) ?: return null
            val rete = cm.activeNetwork ?: return null
            val lp = cm.getLinkProperties(rete) ?: return null
            for (la: LinkAddress in lp.linkAddresses) {
                val ip = la.address?.hostAddress ?: continue
                if (ip.contains(':')) continue
                val pref = la.prefixLength
                if (PharosRete.sottoreteAccettabile(ip, pref)) return Pair(ip, pref)
            }
        } catch (_: Exception) { }
        return null
    }

    private fun stopVpn() {
        PharosRuntime.evento("VPN: stop (tunnel ${if (running) "attivo" else "gia' spento"}, stato=$stato)")
        running = false
        if (stato != "revocata" && stato != "fallita" && stato != "orfana-spenta") stato = "spenta"
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}

        try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Exception) {}
        PharosAvvisi.controllaAltraVpnDopoIlBlocco(applicationContext)
        stopSelf()
    }

    private fun buildNotif(): Notification {
        val launch = packageManager.getLaunchIntentForPackage(packageName)
            ?: Intent(this, MainActivity::class.java)
        val tap = PendingIntent.getActivity(this, 2, launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        return NotificationCompat.Builder(this, CH_ID)
            .setContentTitle("Pharos")
            .setContentText(PharosLingua.t(this, "Blocco dati attivo", "Data block on"))
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentIntent(tap)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun createChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CH_ID, "Pharos VPN", NotificationManager.IMPORTANCE_LOW)
            ch.description = PharosLingua.t(this, "Blocco dati durante la guida", "Data block while driving")
            ch.setShowBadge(false)
            ch.enableVibration(false)
            (getSystemService(NotificationManager::class.java)).createNotificationChannel(ch)
        }
    }

    override fun onRevoke()  {

        PharosRuntime.evento("VPN: onRevoke — revocata dal sistema (altra VPN o consenso tolto): non riaccendo")
        stato = "revocata"; ultimoEsito = "revocata dal sistema (altra VPN o consenso tolto)"

        running = false

        PharosAvvisi.bloccoDatiNonAttivo(this)
        stopVpn(); super.onRevoke()
    }
    override fun onDestroy() {
        if (running) {
            stato = "distrutta"; ultimoEsito = "onDestroy con tunnel attivo"
            PharosRuntime.evento("VPN: onDestroy con il tunnel ATTIVO (distrutta dal sistema o fermata senza richiesta)")
        } else PharosRuntime.evento("VPN: onDestroy")
        running = false
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        try { stopForeground(STOP_FOREGROUND_REMOVE) } catch (_: Exception) {}
        try { (getSystemService(NotificationManager::class.java)).cancel(NOTIF_ID) } catch (_: Exception) {}
        super.onDestroy()
    }
}
