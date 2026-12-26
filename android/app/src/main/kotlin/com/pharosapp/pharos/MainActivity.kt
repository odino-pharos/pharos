package com.pharosapp.pharos

import android.app.Activity
import android.content.Intent
import android.content.Context
import android.net.VpnService
import android.os.Build
import io.flutter.embedding.android.FlutterActivity
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import android.speech.tts.TextToSpeech
import java.util.Locale
import com.pharosapp.pharos.motore30.RegistroFaseA
import com.pharosapp.pharos.motore30.ModelloPersistente

class MainActivity : FlutterActivity() {

    companion object {
        private const val CH      = "com.example.sereno/drive"
        private const val VPN_REQ = 7777
        private const val VPN_REQ_AVVISO = 7778

        const val EXTRA_CHIEDI_VPN = "pharos_chiedi_vpn"

        const val EXTRA_APRI_CONDIVIDI = "pharos_apri_condividi"
        @Volatile var apriCondividiRichiesto = false

        const val EXTRA_CHIEDI_TERMINA = "pharos_chiedi_termina"
        private const val AZIONE_CHIEDI_TERMINA = "com.pharosapp.pharos.CHIEDI_TERMINA"
        @Volatile var chiediTerminaRichiesto = false

        fun intentoTermina(ctx: Context, codice: Int): android.app.PendingIntent {
            val i = Intent(ctx, MainActivity::class.java)
                .setAction(AZIONE_CHIEDI_TERMINA)
                .putExtra(EXTRA_CHIEDI_TERMINA, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            return android.app.PendingIntent.getActivity(ctx, codice, i,
                android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE)
        }

        const val PHAROS_BUILD = "3.8.7"

        const val PHAROS_MAIL = "pharosapp.dev@gmail.com"
    }

    private var vpnResult: MethodChannel.Result? = null

    private var consensoAvvisoAperto = false

    private fun chiediConsensoDaAvviso(i: Intent?) {

        if (i?.getBooleanExtra(EXTRA_CHIEDI_TERMINA, false) == true) {
            i.removeExtra(EXTRA_CHIEDI_TERMINA)
            if ((i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) {
                chiediTerminaRichiesto = true
                PharosLog.write(PharosLog.T_USER, "TERMINA toccato nella notifica — l'app chiede conferma (stato=${DriveService.state} vpn=${DriveService.vpnActive})")
            }
        }

        if (i?.getBooleanExtra(EXTRA_APRI_CONDIVIDI, false) == true) {
            i.removeExtra(EXTRA_APRI_CONDIVIDI)
            if ((i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0) apriCondividiRichiesto = true
        }
        if (i?.getBooleanExtra(EXTRA_CHIEDI_VPN, false) != true) return
        i.removeExtra(EXTRA_CHIEDI_VPN)

        if ((i.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0 || !DriveService.isRunning) {
            PharosLog.write(PharosLog.T_VPN, "consenso VPN dalla notifica: richiesta vecchia o nessun tragitto — non la apro"); return
        }
        if (consensoAvvisoAperto || vpnResult != null) return

        val r = try { VpnService.prepare(this) } catch (t: Throwable) { PharosRuntime.errore("app.consensoVpn", t); null }
        if (r == null) { PharosAvvisi.registraConsenso(this, true); PharosLog.write(PharosLog.T_VPN, "consenso VPN dalla notifica: gia' presente — il Guardiano riaccende il blocco"); return }
        try { consensoAvvisoAperto = true; startActivityForResult(r, VPN_REQ_AVVISO) }
        catch (t: Throwable) { consensoAvvisoAperto = false; PharosRuntime.errore("app.consensoVpn.apri", t) }
    }
    private var testTts: TextToSpeech? = null
    private var testTtsReady = false

    private val killReceiver = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) {

            if (!DriveService.killUiPending()) return
            DriveService.clearKillUi()
            finishAndRemoveTask()
        }
    }

    override fun configureFlutterEngine(fe: FlutterEngine) {
        super.configureFlutterEngine(fe)

        PharosLog.sessionHeader(this)
        registraChiusura()

        PharosRuntime.avvia(this, "utente")
        PharosRuntime.diagnosiSuApertura(this)

        RipartenzaJob.pianifica(this)
        RipartenzaJob.togliAvvisoSpenta(this)
        RipartenzaJob.togliAvvisoGuardianoRifiutato(this)

        if (intent?.getBooleanExtra(DriveService.EXTRA_KILL_UI, false) != true) {
            PharosLog.write(PharosLog.T_USER, "app APERTA dall'utente")
            PharosAvvio.appAperta(this)
            PharosAvvio.annullaTermina(this)
            chiediConsensoDaAvviso(intent)
        }
        MethodChannel(fe.dartExecutor.binaryMessenger, CH).setMethodCallHandler { call, result ->
            when (call.method) {
                "prepareVpn" -> {

                    if (PharosAvvisi.qualcheVpnAttiva(this) != false) {
                        PharosLog.write(PharosLog.T_VPN, "permesso VPN non chiesto: c'e' un'altra VPN accesa e fuori dalla guida non si tocca")
                        result.success(PharosAvvisi.consensoVpnMancante(this) == false); return@setMethodCallHandler
                    }
                    val i = VpnService.prepare(this)
                    if (i == null) PharosAvvisi.registraConsenso(this, true)

                    if (i != null && (vpnResult != null || consensoAvvisoAperto)) result.success(false)
                    else if (i != null) { vpnResult = result; startActivityForResult(i, VPN_REQ) }
                    else result.success(true)
                }
                "start"   -> { PharosLog.write(PharosLog.T_USER, "protezione avviata a mano dall'app"); result.success(startDrive()) }
                "stop"    -> { PharosLog.write(PharosLog.T_USER, "stop richiesto dall'app"); sendToService(DriveService.ACTION_STOP); result.success(true) }

                "stopBarra" -> {
                    PharosLog.write(PharosLog.T_USER, "BARRA ROSSA trascinata nell'app (stato=${DriveService.state} vpn=${DriveService.vpnActive})")
                    if (DriveService.isRunning) sendToService(DriveService.ACTION_STOP_BARRA)
                    result.success(true)
                }

                "terminaConfermato" -> {
                    PharosLog.write(PharosLog.T_USER, "TERMINA confermato nell'app")
                    if (DriveService.isRunning) sendToService(DriveService.ACTION_STOP)
                    else startService(Intent(this, AutoStartService::class.java).apply { action = AutoStartService.ACTION_STOP_USER })
                    result.success(true)
                }
                "arrived" -> { sendToService(DriveService.ACTION_ARRIVED); result.success(true) }

                "tachimetro" -> {
                    if (call.argument<Boolean>("acceso") == true && inPrimoPiano) PharosTachimetro.accendi(this) else PharosTachimetro.spegni()
                    result.success(true)
                }
                "tachimetroLettura" -> result.success(PharosTachimetro.lettura(this))

                "versionePlay" -> result.success(PharosVersione.PLAY)
                "faseAStato" -> {
                    val s = com.pharosapp.pharos.motore30.PharosFaseA.statoBreve()
                    result.success(mapOf(
                        "maturita" to s.maturita.name,
                        "validate" to s.famiglieValidate,
                        "totali" to s.famiglieTotali,
                        "ultimoSalvataggioMs" to (s.ultimoSalvataggioMs ?: -1L),

                        "copertura" to s.copertura,
                        "smentiteEccessive" to s.smentiteEccessive,
                        "coperturaPct" to (if (s.coperturaFrazione.isNaN()) -1.0 else s.coperturaFrazione * 100.0),
                        "coperturaMinPct" to (1.0 - com.pharosapp.pharos.motore30.Leggi.FRAZIONE) * 100.0
                    ))
                }
                "openLocationSettings" -> {
                    try {
                        val i = Intent(android.provider.Settings.ACTION_LOCATION_SOURCE_SETTINGS)
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(i)
                        result.success(true)
                    } catch (e: Exception) { result.success(false) }
                }

                "testSuono" -> {
                    val vol = (call.argument<Int>("vol") ?: 100).coerceIn(10, 100) / 100f
                    val acceso = call.argument<Boolean>("acceso") ?: true
                    try {
                        val mp = android.media.MediaPlayer.create(this, if (acceso) R.raw.glissando_blocco_scende else R.raw.glissando_ripristino_sale)
                        if (mp != null) {
                            try { mp.setVolume(vol, vol) } catch (_: Exception) {}
                            mp.setOnCompletionListener { it.release() }

                            mp.setOnErrorListener { m, _, _ -> try { m.release() } catch (_: Exception) {}; true }
                            try { mp.start() } catch (_: Exception) { try { mp.release() } catch (_: Exception) {} }
                        }
                    } catch (_: Exception) {}
                    result.success(true)
                }
                "testVoice" -> {
                    val rate = (call.argument<Int>("rate") ?: 100).coerceIn(80, 120) / 100f
                    val lang = call.argument<String>("lang") ?: "it"
                    speakTest(rate, lang)
                    result.success(true)
                }
                "getState" -> {
                    val lm = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
                    val gpsOn = try { lm?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) ?: false } catch (_: Exception) { false }
                    result.success(mapOf(
                        "state"       to DriveService.state.name,
                        "speed"       to DriveService.speedKmh,
                        "speedIncerta" to DriveService.velocitaIncerta,
                        "avgSpeed"    to DriveService.avgSpeedKmh,
                        "startMs"     to DriveService.sessionStartMs,
                        "km"          to DriveService.sessionKm,
                        "vpn"         to DriveService.vpnActive,
                        "running"     to DriveService.isRunning,

                        "apriCondividi" to (apriCondividiRichiesto.also { apriCondividiRichiesto = false }),

                        "chiediTermina" to (chiediTerminaRichiesto.also { chiediTerminaRichiesto = false }),
                        "gpsLost"     to DriveService.gpsLost,
                        "hadFix"      to DriveService.hadFirstFix,
                        "gpsEnabled"  to gpsOn,
                        "closingInMs" to DriveService.closingInMs,

                        "pausaFinoMs" to (if (PharosPausa.attiva(this)) PharosPausa.finoMs(this) else 0L),
                        "ascolto" to AutoStartService.running,

                        "gestoUltimoMs" to PharosPausa.ultimoUsoMs(this)
                    ))
                }

                "riprendi" -> {
                    PharosPausa.annulla(this, "Riprendi ora dall'app")
                    PharosAvvio.annullaTermina(this)
                    result.success(if (!DriveService.isRunning) avviaSentinellaDallApp() else true)
                }

                "autoStart" -> {

                    if (DriveService.isRunning) {
                        PharosLog.write(PharosLog.T_USER, "richiesta accensione Sentinella IGNORATA (Guardiano già attivo)")
                        result.success(true); return@setMethodCallHandler
                    }
                    PharosLog.write(PharosLog.T_USER, "richiesta accensione Sentinella dall'app")
                    PharosAvvio.annullaTermina(this)
                    result.success(avviaSentinellaDallApp())
                }
                "autoStop" -> {
                    PharosLog.write(PharosLog.T_USER, "richiesto spegnimento Sentinella dall'app")
                    startService(Intent(this, AutoStartService::class.java).apply { action = AutoStartService.ACTION_STOP })
                    result.success(true)
                }

                "autoState" -> {
                    val p = getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
                    val enabled = try { p.getBoolean(AutoStartService.PREF_ENABLED, false) } catch (_: Exception) { false }

                    val age  = AutoStartService.beatAgeMs(p)

                    val stale = age >= 0L && age > AutoStartService.HEARTBEAT_MS * 3 && !AutoStartService.running

                    val lmA = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
                    val gpsOnA = try { lmA?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) ?: false } catch (_: Exception) { false }
                    val hibernOkA = try {
                        if (Build.VERSION.SDK_INT >= 30) packageManager.isAutoRevokeWhitelisted
                        else true
                    } catch (_: Exception) { true }

                    PharosLog.write(PharosLog.T_TEST,
                        "letturaStato → attivo=$enabled running=${AutoStartService.running} " +
                        "battito=${if (age < 0) "mai scritto" else "$age ms fa"} vecchio=$stale " +
                        "inPausa=${AutoStartService.paused} guidando=${DriveService.isRunning}")
                    result.success(mapOf(
                        "enabled"   to enabled,
                        "running"   to AutoStartService.running,
                        "paused"    to AutoStartService.paused,
                        "reason"    to AutoStartService.lastPauseReason,
                        "verifying" to AutoStartService.verifying,
                        "stale"     to stale,
                        "gpsOn"     to gpsOnA,
                        "hibernOk"  to hibernOkA,
                        "driving"   to DriveService.isRunning,
                        "beatAgeMs" to age,

                        "battPct"   to AutoStartService.battPct,
                        "battTemp"  to AutoStartService.battTemp,
                        "guardia"   to AutoStartService.livelloGuardia,

                        "rtDiagnosi" to PharosRuntime.diagnosi(this),

                        "avvio" to PharosAvvio.diagnosi(this),

                        "salute" to (PharosSalute.comeMappa(PharosSalute.valutazione(this)) +

                            mapOf("altraVpn" to (PharosAvvisi.altraVpnAttiva(this) == true),
                                  "qualcheVpn" to (PharosAvvisi.qualcheVpnAttiva(this) != false),
                                  "fermataUtente" to PharosAvvio.terminataQuestaAccensione(this)))
                    ))
                }

                "avvioCorreggi" -> result.success(PharosAvvio.apriCorrezione(this))
                "avvioRisoltoVisto" -> { PharosAvvio.risoltoVisto(this); result.success(true) }

                "avvioManualeVisto" -> { PharosAvvio.avvioManualeVisto(this); result.success(true) }

                "saluteApri" -> result.success(PharosSalute.apri(this, call.argument<String>("id") ?: ""))

                "cammino" -> {
                    val perm = Build.VERSION.SDK_INT < 29 ||
                        checkSelfPermission("android.permission.ACTIVITY_RECOGNITION") == android.content.pm.PackageManager.PERMISSION_GRANTED
                    result.success(PharosCammino.stato(this, perm))
                }

                "provaPassoAvvia" -> result.success(ProvaPasso.avvia(this,
                    call.argument<Int>("durataS") ?: 120, call.argument<Double>("kmh") ?: Double.NaN))
                "provaPassoFerma" -> { ProvaPasso.ferma(this, "interrotta dall'utente"); result.success(true) }
                "provaPassoStato" -> result.success(ProvaPasso.stato())
                "provaPassoConteggio" -> result.success(ProvaPasso.conteggio(this,
                    call.argument<Int>("passi") ?: -1, call.argument<Double>("kmh") ?: Double.NaN))
                "chiediPermessoPassi" -> {
                    if (Build.VERSION.SDK_INT >= 29) {
                        PharosLog.write(PharosLog.T_USER, "richiesta del permesso Attivita' fisica dalla sezione Cammino")
                        requestPermissions(arrayOf("android.permission.ACTIVITY_RECOGNITION"), 7301)
                    }
                    result.success(true)
                }

                "linguaCambiata" -> {
                    try {
                        if (AutoStartService.running) startService(Intent(this, AutoStartService::class.java).apply { action = AutoStartService.ACTION_AGGIORNA_NOTIFICA })
                        if (DriveService.isRunning) startService(Intent(this, DriveService::class.java).apply { action = DriveService.ACTION_AGGIORNA_NOTIFICA })
                    } catch (_: Exception) {}
                    result.success(true)
                }

                "runtimeDiagnosiVista" -> {
                    PharosRuntime.diagnosiVista(this)
                    result.success(true)
                }
                "batteryOptIgnored" -> {
                    val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                    val ok = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                            pm?.isIgnoringBatteryOptimizations(packageName) ?: false
                        else true
                    } catch (_: Exception) { false }
                    result.success(ok)
                }

                "buildCheck" -> {
                    result.success(mapOf(
                        "main"      to PHAROS_BUILD,
                        "drive"     to DriveService.PHAROS_BUILD,
                        "auto"      to AutoStartService.PHAROS_BUILD,
                        "vpn"       to PharosVpnService.PHAROS_BUILD,
                        "boot"      to BootReceiver.PHAROS_BUILD,
                        "runtime"   to PharosRuntime.PHAROS_BUILD
                    ))
                }

                "autoTest" -> {
                    val p = getSharedPreferences("FlutterSharedPreferences", Context.MODE_PRIVATE)
                    val enabled = try { p.getBoolean(AutoStartService.PREF_ENABLED, false) } catch (_: Exception) { false }
                    val pm = getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
                    val battOk = try {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                            pm?.isIgnoringBatteryOptimizations(packageName) ?: false
                        else true
                    } catch (_: Exception) { false }
                    val sm = getSystemService(Context.SENSOR_SERVICE) as? android.hardware.SensorManager
                    val hasAccel = sm?.getDefaultSensor(android.hardware.Sensor.TYPE_ACCELEROMETER) != null

                    val locOk = checkSelfPermission(if (Build.VERSION.SDK_INT >= 29) android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
                                    else android.Manifest.permission.ACCESS_FINE_LOCATION) ==
                                android.content.pm.PackageManager.PERMISSION_GRANTED
                    val age  = AutoStartService.beatAgeMs(p)

                    val alive = AutoStartService.running ||
                                (if (age >= 0L) age <= AutoStartService.HEARTBEAT_MS * 3 else false)

                    val lmT = getSystemService(Context.LOCATION_SERVICE) as? android.location.LocationManager
                    val gpsOnT = try { lmT?.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) ?: false } catch (_: Exception) { false }

                    val hibernOk = try {
                        if (Build.VERSION.SDK_INT >= 30) packageManager.isAutoRevokeWhitelisted
                        else true
                    } catch (_: Exception) { true }
                    PharosLog.write(PharosLog.T_TEST,
                        "AUTOTEST eseguito → attivo=$enabled vivo=$alive " +
                        "(running=${AutoStartService.running} battito=${if (age < 0) "mai scritto" else "$age ms fa"}) " +
                        "accelerometro=$hasAccel posizioneSempre=$locOk batteriaEsclusa=$battOk " +
                        "guidando=${DriveService.isRunning} inPausa=${AutoStartService.paused} " +
                        "gpsSistema=${if (gpsOnT) "acceso" else "SPENTO"} " +
                        "ibernazione=${if (hibernOk) "esente" else "ATTIVA (Android può revocare i permessi)"}")

                    val rt = PharosRuntime.statoRuntime(this)
                    PharosLog.write(PharosLog.T_RT,
                        "autotest · attivo=$enabled vivo=$alive running=${AutoStartService.running} " +
                        "battito=${if (age < 0) "mai scritto" else "${age / 1000}s fa"} " +
                        "ultimo_avvio=${rt["rtMotivo"]}/${rt["rtTipo"]}/precedente=${rt["rtPrecedente"]}/boot=${rt["rtBoot"]} " +
                        "ultimo_recupero=${rt["rtUltimoRecupero"]} ultima_morte=${rt["rtMorteTipo"]}(${rt["rtMorteCausa"]}) " +
                        "vpn=${rt["rtVpnStato"]}/attiva=${rt["rtVpnAttiva"]}/orfana=${rt["rtVpnOrfana"]} · " +
                        PharosRuntime.fotografia(this).testo())
                    if (enabled && (!alive || !AutoStartService.running) && !DriveService.isRunning)
                        PharosLog.write(PharosLog.T_RT, "autotest · SPIEGAZIONE dello stato non vivo: ${rt["rtSpiegazione"]}")
                    result.success(mapOf(
                        "enabled"  to enabled,
                        "driving"  to DriveService.isRunning,
                        "accel"    to hasAccel,
                        "battOk"   to battOk,
                        "locOk"    to locOk,
                        "alive"    to alive,

                        "gpsOn"    to gpsOnT,
                        "hibernOk" to hibernOk,
                        "paused"   to AutoStartService.paused,
                        "reason"   to AutoStartService.lastPauseReason
                    ) + rt)
                }

                "azzeraTragitti" -> result.success(PharosTragitti.azzera(this, call.argument<Boolean>("mantieni") ?: true))

                "esportaTragitti" -> {
                    val da = (call.argument<Number>("daMs") ?: 0).toLong()
                    val a = (call.argument<Number>("aMs") ?: System.currentTimeMillis()).toLong()
                    val build = try {
                        val pi = packageManager.getPackageInfo(packageName, 0)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
                    } catch (_: Throwable) { -1L }
                    val app = applicationContext
                    Thread {
                        val f = PharosTragitti.pdf(app, da, a, "${PharosLog.PHAROS_BUILD}+$build")
                        runOnUiThread {
                            val ok = try {
                                if (f == null) false else {
                                    val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/pdf"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_SUBJECT, f.name)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    startActivity(Intent.createChooser(send, f.name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                    true
                                }
                            } catch (e: Exception) {
                                PharosLog.write(PharosLog.T_ERR, "esportazione PDF non condivisa: ${e.javaClass.simpleName}")
                                false
                            }
                            try { result.success(ok) } catch (_: Exception) { }
                        }
                    }.start()
                }
                "logRead" -> {
                    PharosLog.write(PharosLog.T_USER, "diario esportato dall'utente")
                    result.success(PharosLog.read())
                }

                "logSize" -> result.success(PharosLog.size())

                "shareLog" -> {
                    val ok = try {
                        val testo = call.argument<String>("text") ?: ""
                        val nome  = call.argument<String>("name") ?: "pharos-diario.txt"
                        val ogg   = call.argument<String>("subject") ?: "Pharos"
                        val dir = java.io.File(cacheDir, "diario").apply { mkdirs() }

                        try { dir.listFiles()?.forEach { it.delete() } } catch (_: Exception) {}
                        val f = java.io.File(dir, nome)
                        f.writeText(testo)
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            this, "$packageName.fileprovider", f)
                        val send = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_STREAM, uri)
                            putExtra(Intent.EXTRA_SUBJECT, ogg)
                            putExtra(Intent.EXTRA_TEXT, ogg)
                            putExtra(Intent.EXTRA_EMAIL, arrayOf(PHAROS_MAIL))
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        val chooser = Intent.createChooser(send, ogg)
                        chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        startActivity(chooser)
                        true
                    } catch (e: Exception) {
                        PharosLog.write(PharosLog.T_ERR, "condivisione diario fallita: ${e.javaClass.simpleName}")
                        false
                    }
                    result.success(ok)
                }

                "shareBundle" -> {

                    PharosLog.write(PharosLog.T_USER, "diario esportato dall'utente")
                    PharosLog.chiudiRipetute()
                    val testoDiario = call.argument<String>("text") ?: ""
                    val nome  = call.argument<String>("name") ?: "pharos-pacchetto.zip"
                    val ogg   = call.argument<String>("subject") ?: "Pharos"
                    val app = applicationContext
                    Thread {
                        val f: java.io.File? = try {
                            val dir = java.io.File(cacheDir, "diario").apply { mkdirs() }
                            try { dir.listFiles()?.forEach { it.delete() } } catch (_: Exception) {}
                            val out = java.io.File(dir, nome)
                            java.util.zip.ZipOutputStream(
                                java.io.BufferedOutputStream(java.io.FileOutputStream(out))
                            ).use { zip ->
                                fun voce(nomeVoce: String, contenuto: String) {
                                    zip.putNextEntry(java.util.zip.ZipEntry(nomeVoce))
                                    zip.write(contenuto.toByteArray(Charsets.UTF_8))
                                    zip.closeEntry()
                                }
                                fun voceDaFile(nomeVoce: String, sorgente: java.io.File) {
                                    if (!sorgente.exists()) return
                                    zip.putNextEntry(java.util.zip.ZipEntry(nomeVoce))
                                    sorgente.inputStream().use { it.copyTo(zip) }
                                    zip.closeEntry()
                                }
                                if (testoDiario.isNotEmpty()) voce("PharosLog.txt", testoDiario)
                                else {

                                    zip.putNextEntry(java.util.zip.ZipEntry("PharosLog.txt"))
                                    zip.write(PharosLog.intestazioneEsportazione().toByteArray(Charsets.UTF_8))
                                    for (v in listOf(true, false)) {
                                        val fd = PharosLog.fileDiario(app, v)
                                        if (fd.exists()) fd.inputStream().use { it.copyTo(zip) }
                                    }
                                    zip.closeEntry()
                                }
                                val cartellaFaseA = java.io.File(filesDir, "faseA")
                                voceDaFile("faseA/faseA.txt", java.io.File(cartellaFaseA, "faseA.txt"))
                                voceDaFile("faseA/modello.txt", java.io.File(cartellaFaseA, "modello.txt"))
                                for (n in 1..8) {
                                    val ruotato = java.io.File(cartellaFaseA, "faseA-$n.txt")
                                    if (ruotato.exists()) voceDaFile("faseA/faseA-$n.txt", ruotato)
                                }
                                voceDaFile("gesti/gesti.txt", PharosGesti.fileCorrente(app))
                                voceDaFile("gesti/gesti-1.txt", PharosGesti.fileVecchio(app))
                                voceDaFile("riassunto/riassunto.txt", PharosLog.fileRiassunto(app, false))
                                voceDaFile("riassunto/riassunto-1.txt", PharosLog.fileRiassunto(app, true))
                                voceDaFile("grezzo/grezzo.txt", PharosCammino.fileGrezzo(app, false))
                                voceDaFile("grezzo/grezzo-1.txt", PharosCammino.fileGrezzo(app, true))

                                for (fp in ProvaPasso.file(app)) voceDaFile("provapasso/${fp.name}", fp)
                            }
                            out
                        } catch (e: Exception) {
                            PharosLog.write(PharosLog.T_ERR, "pacchetto del diario non creato: ${e.javaClass.simpleName}")
                            null
                        }
                        runOnUiThread {
                            val ok = try {
                                if (f == null) false else {
                                    val uri = androidx.core.content.FileProvider.getUriForFile(this, "$packageName.fileprovider", f)
                                    val send = Intent(Intent.ACTION_SEND).apply {
                                        type = "application/zip"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_SUBJECT, ogg)
                                        putExtra(Intent.EXTRA_TEXT, ogg)
                                        putExtra(Intent.EXTRA_EMAIL, arrayOf(PHAROS_MAIL))
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    val chooser = Intent.createChooser(send, ogg)
                                    chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    startActivity(chooser)
                                    true
                                }
                            } catch (e: Exception) {
                                PharosLog.write(PharosLog.T_ERR, "condivisione pacchetto fallita: ${e.javaClass.simpleName}")
                                false
                            }
                            try { result.success(ok) } catch (_: Exception) { }
                        }
                    }.start()
                }

                "apprendimento" -> {
                    val r = try { com.pharosapp.pharos.motore30.PharosFaseA.riepilogoApprendimento() }
                            catch (t: Throwable) { mapOf("attivo" to false) }
                    result.success(r)
                }
                "appBuild" -> {
                    val b = try {
                        val pi = packageManager.getPackageInfo(packageName, 0)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pi.longVersionCode
                        else @Suppress("DEPRECATION") pi.versionCode.toLong()
                    } catch (_: Exception) { -1L }
                    result.success(b.toString())
                }

                "legaleAccettato" -> {
                    val rev = (call.argument<Number>("rev"))?.toLong() ?: -1L
                    val ver = try {
                        val pi = packageManager.getPackageInfo(packageName, 0)
                        pi.versionName + (if (Build.VERSION.SDK_INT >= 28) "+" + pi.longVersionCode else "")
                    } catch (_: Throwable) { call.argument<String>("versione") ?: "?" }

                    val ok = PharosLegale.accettato(this)
                    PharosLog.write(PharosLog.T_USER, "TESTO LEGALE rev. $rev ACCETTATO (testo scorso fino in fondo) · Φάρος $ver · " +
                        (if (ok) "letto dal lato nativo: OK" else "⚠ il lato nativo NON lo vede: i servizi non partiranno") +
                        (if (rev != PharosLegale.REV) " ⚠ rev. diversa da quella nativa (${PharosLegale.REV}): controllare kLegaleRev" else ""))
                    if (ok) PharosLegale.togliAvviso(this)
                    result.success(ok)
                }

                "logClear" -> {
                    PharosLog.clear()
                    PharosLog.write(PharosLog.T_USER, "diario svuotato dall'utente")
                    result.success(true)
                }
                else -> result.notImplemented()
            }
        }
    }

    private fun avviaSentinellaDallApp(): Boolean {

        if (!PharosLegale.accettato(this)) { PharosLegale.avvioRifiutato(this, "app"); return false }
        PharosLegale.togliAvviso(this)
        return try {
            val i = Intent(this, AutoStartService::class.java).apply { action = AutoStartService.ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
            true
        } catch (t: Throwable) { PharosRuntime.errore("app.avvioSentinella", t); false }
    }

    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req == VPN_REQ || req == VPN_REQ_AVVISO) PharosAvvisi.registraConsenso(this, res == Activity.RESULT_OK)
        if (req == VPN_REQ) {
            vpnResult?.success(res == Activity.RESULT_OK)
            vpnResult = null
        }
        if (req == VPN_REQ_AVVISO) {
            consensoAvvisoAperto = false
            PharosLog.write(PharosLog.T_VPN, "consenso VPN dalla notifica: " +
                if (res == Activity.RESULT_OK) "CONCESSO — il Guardiano riaccende il blocco" else "non concesso")
        }
    }

    private val killWatcher = object : Runnable {
        override fun run() {
            if (DriveService.killUiPending()) {
                DriveService.clearKillUi()
                finishAndRemoveTask()
                return
            }
            killHandler.postDelayed(this, 300)
        }
    }
    private val killHandler = android.os.Handler(android.os.Looper.getMainLooper())

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.getBooleanExtra(DriveService.EXTRA_KILL_UI, false)) {
            DriveService.clearKillUi()
            finishAndRemoveTask()
            return
        }
        chiediConsensoDaAvviso(intent)
    }

    @Volatile private var inPrimoPiano = false

    override fun onResume() {
        super.onResume()
        inPrimoPiano = true

        PharosRuntime.controllaVpnOrfana(this, "app-aperta")

        if (intent?.getBooleanExtra(DriveService.EXTRA_KILL_UI, false) == true) {
            intent.removeExtra(DriveService.EXTRA_KILL_UI)
            DriveService.clearKillUi()
            finishAndRemoveTask()
            return
        }

        RipartenzaJob.togliAvvisoGuardianoRifiutato(this)

        if (DriveService.killUiPending()) {
            DriveService.clearKillUi()
            finishAndRemoveTask()
            return
        }

        DriveService.clearKillUi()
        killHandler.removeCallbacks(killWatcher)
        killHandler.postDelayed(killWatcher, 300)
    }

    override fun onPause() {
        killHandler.removeCallbacks(killWatcher)
        inPrimoPiano = false
        PharosTachimetro.spegni()
        super.onPause()
    }

    private var chiusuraRegistrata = false
    private fun registraChiusura() {
        if (chiusuraRegistrata) return
        try {
            val f = android.content.IntentFilter(DriveService.ACTION_KILL_UI)
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(killReceiver, f, Context.RECEIVER_NOT_EXPORTED)
            else registerReceiver(killReceiver, f)
            chiusuraRegistrata = true
        } catch (_: Exception) {}
    }

    private fun startDrive(): Boolean {
        if (!PharosLegale.accettato(this)) { PharosLegale.avvioRifiutato(this, "app (protezione manuale)"); return false }
        return try {
            val i = Intent(this, DriveService::class.java).apply { action = DriveService.ACTION_START }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(i) else startService(i)
            true
        } catch (t: Throwable) { PharosRuntime.errore("app.avvioGuardiano", t); false }
    }

    private fun sendToService(action: String) {
        startService(Intent(this, DriveService::class.java).apply { this.action = action })
    }

    private fun speakTest(rate: Float, lang: String) {
        val phrase = if (lang == "en") "Pharos. This is my voice." else "Faros. Questa è la mia voce."
        fun go() {
            try {
                testTts?.language = if (lang == "en") Locale.ENGLISH else Locale.ITALIAN
                testTts?.setPitch(0.88f)
                testTts?.setSpeechRate(rate)
                testTts?.speak(phrase, TextToSpeech.QUEUE_FLUSH, null, "pharos_test")
            } catch (_: Exception) {}
        }
        if (testTts == null) {
            testTts = TextToSpeech(this) { s -> if (s == TextToSpeech.SUCCESS) { testTtsReady = true; go() } }
        } else if (testTtsReady) go()
    }

    override fun onDestroy() {
        killHandler.removeCallbacks(killWatcher)
        PharosTachimetro.spegni()
        if (chiusuraRegistrata) { try { unregisterReceiver(killReceiver) } catch (_: Exception) {}; chiusuraRegistrata = false }
        DriveService.clearKillUi()
        try { testTts?.stop(); testTts?.shutdown() } catch (_: Exception) {}
        testTts = null
        super.onDestroy()
    }
}
