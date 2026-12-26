package com.pharosapp.pharos.logic

object PharosRete {

    val NAVIGAZIONE = listOf(
        "com.google.android.apps.maps",
        "com.waze",
        "com.tomtom.speedcams",
        "com.tomtom.gplay.navapp",
        "com.here.app.maps",
        "de.sygic.aura",
        "com.sygic.aura",
        "com.inrix.android",
        "ru.yandex.yandexnavi",
        "ru.yandex.yandexmaps",
        "com.mapfactor.navigator",
        "net.osmand.plus",
        "net.osmand",
        "app.organicmaps",
        "com.garmin.android.apps.connectmobile",
        "de.telekom.navigator",
        "com.navngo.igo.javaclient",
        "cz.aponia.bor3"
    )

    val AUDIO = listOf(
        "com.amazon.mp3",
        "com.spotify.music",
        "com.google.android.apps.youtube.music",
        "com.apple.android.music",
        "deezer.android.app",
        "com.aspiro.tidal",
        "com.audible.application",
        "com.soundcloud.android",
        "com.bambuna.podcastaddict",
        "tunein.player",
        "com.clearchannel.iheartradio.controller",
        "it.rai.play.radio"
    )

    val SISTEMA = listOf(
        "com.google.android.projection.gearhead",
        "com.google.android.gms",
        "com.google.android.gsf",
        "com.android.vending",
        "com.google.android.googlequicksearchbox",
        "com.google.android.apps.docs",
        "com.google.android.deskclock",
        "com.sec.android.app.clockpackage",
        "com.android.systemui",
        "com.google.android.ims",
        "com.samsung.android.app.routines",
        "com.sec.android.app.launcher",
        "com.google.android.dialer",
        "com.samsung.android.dialer",
        "com.google.android.apps.wellbeing",
        "com.samsung.android.messaging",

        "com.google.android.apps.messaging",

        "com.sec.android.app.shealth",
        "com.google.android.apps.safetyhub",
        "com.android.emergency",
        "com.google.android.marvin.talkback",

        "com.google.android.apps.kids.familylink",
        "com.google.android.apps.kids.familylinkhelper",
        "com.microsoft.familysafety",
        "com.symantec.familysafety"
    )

    val ASSISTENTI_VOCALI = listOf(
        "com.google.android.apps.bard",
        "com.openai.chatgpt",
        "com.anthropic.claude",
        "com.microsoft.copilot",

        "com.google.android.apps.labs.language.tailwind"
    )

    val SERVIZI_STRADA = listOf(

        "uk.co.novaware.telepass.android",
        "it.unipolsai.move",
        "it.autostrade.hma",
        "net.easypark.android",
        "net.pluservice.myCicero",
        "com.eni.enilive",
        "it.italianapetroli.drive.android",
        "com.enel.mobile.recharge2",
        "com.bepower.BeCharge",
        "com.cleevio.ionity.android.app",
        "com.xitaso.plugsurfing",
        "it.aci.informatica.ACISpace",
        "com.google.android.apps.walletnfcrel",
        "com.samsung.android.spay",
        "com.posteitaliane.spim"
    )

    val EMERGENZA = listOf(
        "it.Beta80Group.whereareu"
    )

    val VOCE = listOf(
        "com.loudtalks"
    )

    val MAI_ESENTABILI = listOf(
        "com.instagram.android",
        "com.zhiliaoapp.musically",
        "com.ss.android.ugc.trill",
        "com.facebook.katana",
        "com.facebook.lite",
        "com.twitter.android",
        "com.x.android",
        "com.snapchat.android",
        "com.reddit.frontpage",
        "com.google.android.youtube",
        "com.netflix.mediaclient",
        "com.pinterest",
        "com.linkedin.android",
        "tv.twitch.android.app",
        "com.disney.disneyplus",
        "com.amazon.avod.thirdpartyclient",

        "com.android.chrome",
        "com.microsoft.emmx",
        "org.mozilla.firefox",
        "com.opera.browser",
        "com.brave.browser",
        "com.sec.android.app.sbrowser",
        "com.duckduckgo.mobile.android",

        "com.whatsapp",
        "com.whatsapp.w4b",
        "org.telegram.messenger",

        "org.telegram.messenger.web",
        "org.telegram.plus",
        "org.thunderdog.challegram",
        "com.facebook.orca",
        "com.discord",
        "org.thoughtcrime.securesms",
        "com.viber.voip"

    )

    val ELENCO_FISSO: List<String>
        get() = NAVIGAZIONE + AUDIO + SISTEMA + SERVIZI_STRADA + EMERGENZA + VOCE + ASSISTENTI_VOCALI

    fun esenti(extra: List<String> = emptyList(), assistentiIA: Boolean = true,
               automatici: Collection<String> = emptyList(),
               vetoAutomatici: Collection<String> = emptyList()): List<String> {
        val scritti = scritti(extra, assistentiIA)
        val vietati = (MAI_ESENTABILI + vetoAutomaticoApplicato(vetoAutomatici, extra, assistentiIA)).toHashSet()

        return (scritti + automatici).distinct().filter { it.isNotBlank() && it !in vietati }
    }

    fun scritti(extra: List<String> = emptyList(), assistentiIA: Boolean = true): List<String> =
        NAVIGAZIONE + AUDIO + SISTEMA + SERVIZI_STRADA + EMERGENZA + VOCE +
            (if (assistentiIA) ASSISTENTI_VOCALI else emptyList()) + extra

    fun vetoAutomaticoApplicato(vetoAutomatici: Collection<String>, extra: List<String> = emptyList(),
                                assistentiIA: Boolean = true): List<String> {
        val s = scritti(extra, assistentiIA).toHashSet()
        return vetoAutomatici.distinct().filter { it !in s }
    }

    fun vetoAutomaticoScavalcato(vetoAutomatici: Collection<String>, extra: List<String> = emptyList(),
                                 assistentiIA: Boolean = true): List<String> {
        val s = scritti(extra, assistentiIA).toHashSet()
        return vetoAutomatici.distinct().filter { it in s && it !in MAI_ESENTABILI }
    }

    fun automaticiAmmessi(trovati: Collection<String>, assistentiIA: Boolean): List<String> =
        if (assistentiIA) trovati.distinct() else trovati.distinct().filter { it !in ASSISTENTI_VOCALI }

    data class Rotta(val indirizzo: String, val prefisso: Int)

    fun rotteEscludendo(ip: String, prefisso: Int): List<Rotta> {
        if (prefisso < 1 || prefisso > 32) return emptyList()
        val base = aIntero(ip) ?: return emptyList()
        val maschera = if (prefisso == 32) -1 else (-1 shl (32 - prefisso))
        val rete = base and maschera
        val fuori = ArrayList<Rotta>(prefisso)
        for (i in 0 until prefisso) {
            val bit = 1 shl (31 - i)
            val indirizzo = (rete xor bit) and (-1 shl (31 - i))
            fuori.add(Rotta(aTesto(indirizzo), i + 1))
        }
        return fuori
    }

    fun aIntero(ip: String): Int? {
        val p = ip.trim().split('.')
        if (p.size != 4) return null
        var v = 0
        for (parte in p) {
            val n = parte.toIntOrNull() ?: return null
            if (n < 0 || n > 255) return null
            v = (v shl 8) or n
        }
        return v
    }

    fun aTesto(v: Int): String =
        "${(v ushr 24) and 0xFF}.${(v ushr 16) and 0xFF}.${(v ushr 8) and 0xFF}.${v and 0xFF}"

    fun sottoreteAccettabile(ip: String, prefisso: Int): Boolean {
        if (prefisso < 16 || prefisso > 32) return false
        return aIntero(ip) != null
    }
}
