package com.pharosapp.pharos

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager
import android.view.accessibility.AccessibilityManager

object PharosRiconoscimento {

    data class Livello(val sigla: String, val nome: String, val pacchetti: List<String>, val errore: Boolean)

    data class Esito(val livelli: List<Livello>) {
        val liberi: List<String> get() = livelli.filter { it.sigla != "V" }.flatMap { it.pacchetti }.distinct()
        val veto: List<String> get() = livelli.filter { it.sigla == "V" }.flatMap { it.pacchetti }.distinct()
        val errori: Int get() = livelli.count { it.errore }
    }

    private const val CAR_APP = "androidx.car.app.CarAppService"

    fun rileva(ctx: Context): Esito {
        val me = ctx.packageName
        val L = ArrayList<Livello>(8)
        L += servizi(ctx, "A", "audio", Intent("android.media.browse.MediaBrowserService"))
        L += servizi(ctx, "B", "voci", Intent("android.intent.action.TTS_SERVICE"))
        L += servizi(ctx, "C", "navigazione", Intent(CAR_APP).addCategory("androidx.car.app.category.NAVIGATION"))
        L += unisci("D", "luoghi", listOf(
            servizi(ctx, "D", "luoghi", Intent(CAR_APP).addCategory("androidx.car.app.category.POI")),
            servizi(ctx, "D", "luoghi", Intent(CAR_APP).addCategory("androidx.car.app.category.PARKING")),
            servizi(ctx, "D", "luoghi", Intent(CAR_APP).addCategory("androidx.car.app.category.CHARGING"))))
        L += servizi(ctx, "E", "pagamenti", Intent("android.nfc.cardemulation.action.HOST_APDU_SERVICE"))
        L += telefono(ctx)
        L += accessibilita(ctx)
        L += servizi(ctx, "V", "veto messaggi", Intent(CAR_APP).addCategory("androidx.car.app.category.MESSAGING"))

        return Esito(L.map { it.copy(pacchetti = it.pacchetti.filter { p -> p.isNotBlank() && p != me }.distinct().sorted()) })
    }

    @Suppress("DEPRECATION")
    private fun servizi(ctx: Context, sigla: String, nome: String, intent: Intent): Livello = try {
        val r = ctx.packageManager.queryIntentServices(intent, 0)
        Livello(sigla, nome, r.mapNotNull { it.serviceInfo?.packageName }, false)
    } catch (t: Throwable) {
        PharosRuntime.errore("riconoscimento.$sigla", t)
        Livello(sigla, nome, emptyList(), true)
    }

    private fun unisci(sigla: String, nome: String, parti: List<Livello>) =
        Livello(sigla, nome, parti.flatMap { it.pacchetti }, parti.any { it.errore })

    private fun telefono(ctx: Context): Livello = try {
        val tm = ctx.getSystemService(TelecomManager::class.java)
        Livello("F", "telefono", listOfNotNull(tm?.defaultDialerPackage), false)
    } catch (t: Throwable) {
        PharosRuntime.errore("riconoscimento.F", t)
        Livello("F", "telefono", emptyList(), true)
    }

    private fun accessibilita(ctx: Context): Livello = try {
        val am = ctx.getSystemService(AccessibilityManager::class.java)
        val attivi = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK) ?: emptyList()
        Livello("G", "accessibilità", attivi.mapNotNull { it.resolveInfo?.serviceInfo?.packageName }, false)
    } catch (t: Throwable) {
        PharosRuntime.errore("riconoscimento.G", t)
        Livello("G", "accessibilità", emptyList(), true)
    }

    fun rigaDiario(e: Esito, play: Boolean): String {
        val pezzi = e.livelli.joinToString(" · ") { l ->
            val n = if (l.errore) "ERRORE" else "${l.pacchetti.size}"
            if (play || l.pacchetti.isEmpty()) "${l.sigla} ${l.nome}=$n"
            else "${l.sigla} ${l.nome}=$n [${l.pacchetti.joinToString(",")}]"
        }
        val coda = if (e.errori > 0) " · ${e.errori} livelli non letti: per quelli vale solo l'elenco scritto" else ""
        return "RICONOSCIMENTO AUTOMATICO: $pezzi$coda"
    }
}
